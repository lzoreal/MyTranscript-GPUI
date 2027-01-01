//! 本地持久化（IO 边界）：`%LOCALAPPDATA%\myt-gpui\state.json`。
//!
//! 存档形状、版本号与迁移规则在 `mt-core::store`；这里只做：
//! - 决定路径；
//! - 原子写（tmp → 备份上一版 → rename）；
//! - 坏档隔离（改名 `state.json.bad-<ts>`，不静默丢数据）。

use std::fs;
use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::OnceLock;

pub use mt_core::rules::{
    RuleCtx, RuleSort, RuleStatus, ShowGroup, SmartRule, apply_rule, group_filter,
};
pub use mt_core::store::{
    AdEdit, BITE_MAX, BITE_SPAN, Bite, Bookmark, ContMode, CueFav, EXCERPT_MAX, Excerpt, InboxItem,
    LangMode, ListenEntry, NoteSaved, PlItemSaved, PlaylistSaved, PosItem, QueueOrder, SCHEMA,
    Saved, ShowPref, SkipLevel, StudyLang, ThemeKind, ThemePack, VideoItem, migrate, parse,
};
pub use mt_core::study::{STATUS_IGNORED, STATUS_KNOWN, STATUS_LEARNING, Stats, Study, VocabItem};

/// 存档目录。`MYT_STATE_DIR` 可把它整体指到别处 —— 自动化验收要验「点了真的落盘」，
/// 不能拿用户自己的存档当靶子（配合 `MYT_WRITE=1` 才允许在注入模式下写档）。
///
/// 路径在进程内只解析一次（首次调用），之后所有 `store::dir()` 都是纯内存读，
/// 不在每个渲染/IO 调用里反复读环境变量与 `create_dir_all`。
pub fn dir() -> PathBuf {
    static DIR: OnceLock<PathBuf> = OnceLock::new();
    DIR.get_or_init(|| {
        let p = resolve_dir(
            crate::probe::var_os("MYT_STATE_DIR"),
            std::env::var_os("LOCALAPPDATA"),
        );
        let _ = fs::create_dir_all(&p);
        p
    })
    .clone()
}

/// 解析存档目录：空的 `MYT_STATE_DIR`（脚本里 `$env:MYT_STATE_DIR=''` 很常见）
/// 不能当成相对路径 `""`，否则所有存档/缓存会写进当前工作目录；这里回退默认目录。
fn resolve_dir(state: Option<std::ffi::OsString>, local: Option<std::ffi::OsString>) -> PathBuf {
    if let Some(d) = state
        && !d.is_empty()
    {
        return PathBuf::from(d);
    }
    local
        .filter(|v| !v.is_empty())
        .map(PathBuf::from)
        .unwrap_or_else(std::env::temp_dir)
        .join("myt-gpui")
}

pub fn path() -> PathBuf {
    dir().join("state.json")
}

pub fn load() -> Option<Saved> {
    load_from(&path())
}

/// 机密字段（AI Key / 翻译 Key）在磁盘上的加密前缀。
/// 形如 `dpapi:v1:<hex>`，由 Windows DPAPI（当前登录用户作用域）保护；
/// 内存里的 `Saved` / `Prefs` 仍是明文，只在落盘/读盘边界加解密。
pub(crate) const SECRET_PREFIX: &str = "dpapi:v1:";

fn hex_encode(bytes: &[u8]) -> String {
    const HEX: &[u8; 16] = b"0123456789abcdef";
    let mut s = String::with_capacity(bytes.len() * 2);
    for &b in bytes {
        s.push(HEX[(b >> 4) as usize] as char);
        s.push(HEX[(b & 0xf) as usize] as char);
    }
    s
}

fn hex_decode(s: &str) -> Option<Vec<u8>> {
    if !s.len().is_multiple_of(2) {
        return None;
    }
    let mut out = Vec::with_capacity(s.len() / 2);
    let bytes = s.as_bytes();
    let nib = |c: u8| -> Option<u8> {
        match c {
            b'0'..=b'9' => Some(c - b'0'),
            b'a'..=b'f' => Some(c - b'a' + 10),
            b'A'..=b'F' => Some(c - b'A' + 10),
            _ => None,
        }
    };
    for pair in bytes.as_chunks::<2>().0 {
        out.push((nib(pair[0])? << 4) | nib(pair[1])?);
    }
    Some(out)
}

#[cfg(windows)]
fn dpapi_protect(data: &[u8]) -> Result<Vec<u8>, String> {
    use windows::Win32::Foundation::{HLOCAL, LocalFree};
    use windows::Win32::Security::Cryptography::{
        CRYPT_INTEGER_BLOB, CRYPTPROTECT_UI_FORBIDDEN, CryptProtectData,
    };
    use windows::core::PCWSTR;
    let desc: Vec<u16> = "myt-gpui secret\0".encode_utf16().collect();
    let input = CRYPT_INTEGER_BLOB {
        cbData: data.len() as u32,
        pbData: data.as_ptr() as *mut u8,
    };
    let mut output = CRYPT_INTEGER_BLOB::default();
    // SAFETY: input points to a live slice; output is an empty out-param the API fills with a
    // LocalAlloc buffer; we immediately copy it out and free it with LocalFree.
    unsafe {
        CryptProtectData(
            &input,
            PCWSTR(desc.as_ptr()),
            None,
            None,
            None,
            CRYPTPROTECT_UI_FORBIDDEN,
            &mut output,
        )
        .map_err(|e| format!("CryptProtectData: {e}"))?;
        let out = std::slice::from_raw_parts(output.pbData, output.cbData as usize).to_vec();
        let _ = LocalFree(Some(HLOCAL(output.pbData.cast())));
        Ok(out)
    }
}

#[cfg(windows)]
fn dpapi_unprotect(data: &[u8]) -> Result<Vec<u8>, String> {
    use windows::Win32::Foundation::{HLOCAL, LocalFree};
    use windows::Win32::Security::Cryptography::{
        CRYPT_INTEGER_BLOB, CRYPTPROTECT_UI_FORBIDDEN, CryptUnprotectData,
    };
    let input = CRYPT_INTEGER_BLOB {
        cbData: data.len() as u32,
        pbData: data.as_ptr() as *mut u8,
    };
    let mut output = CRYPT_INTEGER_BLOB::default();
    // SAFETY: input points to a live slice; output is an empty out-param the API fills with a
    // LocalAlloc buffer; we immediately copy it out and free it with LocalFree.
    unsafe {
        CryptUnprotectData(
            &input,
            None,
            None,
            None,
            None,
            CRYPTPROTECT_UI_FORBIDDEN,
            &mut output,
        )
        .map_err(|e| format!("CryptUnprotectData: {e}"))?;
        let out = std::slice::from_raw_parts(output.pbData, output.cbData as usize).to_vec();
        let _ = LocalFree(Some(HLOCAL(output.pbData.cast())));
        Ok(out)
    }
}

/// 把明文机密封进 `dpapi:v1:<hex>`；空串保持空串（未配置）。
pub(crate) fn seal_secret(plain: &str) -> crate::error::AppResult<String> {
    if plain.is_empty() || plain.starts_with(SECRET_PREFIX) {
        return Ok(plain.to_string());
    }
    #[cfg(windows)]
    {
        let blob = dpapi_protect(plain.as_bytes()).map_err(crate::error::AppError::other)?;
        Ok(format!("{SECRET_PREFIX}{}", hex_encode(&blob)))
    }
    #[cfg(not(windows))]
    {
        // 非 Windows 构建不落盘机密（避免悄悄存明文）；内存态仍可用。
        Ok(String::new())
    }
}

/// 解开磁盘上的机密；空串/非加密历史明文原样返回（并在 `load_from` 里自动迁移加密）。
pub(crate) fn open_secret(stored: &str) -> crate::error::AppResult<String> {
    if stored.is_empty() || !stored.starts_with(SECRET_PREFIX) {
        return Ok(stored.to_string());
    }
    #[cfg(windows)]
    {
        let body = &stored[SECRET_PREFIX.len()..];
        let blob = hex_decode(body).ok_or_else(|| crate::error::AppError::other("密钥编码损坏"))?;
        let plain = dpapi_unprotect(&blob).map_err(crate::error::AppError::other)?;
        String::from_utf8(plain).map_err(|_| crate::error::AppError::other("密钥不是合法文本"))
    }
    #[cfg(not(windows))]
    {
        let _ = stored;
        Err(crate::error::AppError::other(
            "非 Windows 环境无法解密 DPAPI 密钥",
        ))
    }
}

/// DPAPI 解不开的密文不能直接丢：保留到同目录的 `state.json.secrets-kept`，
/// 即使后续自动写档把内存里的空 Key 写回 state.json，原密文仍可人工恢复。
fn keep_unreadable_secret(p: &Path, name: &str, stored: &str) {
    // 从 `.bak` 恢复时也要落到主档旁边的同一个 sidecar，不能拼出 `state.json.json.secrets-kept`。
    let file = p
        .file_name()
        .and_then(|s| s.to_str())
        .unwrap_or("state.json");
    let base = file.strip_suffix(".bak").unwrap_or(file);
    let keep = p.with_file_name(format!("{base}.secrets-kept"));
    let line = format!("{name}\t{stored}");
    let mut body = fs::read_to_string(&keep).unwrap_or_default();
    if body.lines().any(|l| l == line) {
        return;
    }
    if !body.is_empty() && !body.ends_with('\n') {
        body.push('\n');
    }
    body.push_str(&line);
    body.push('\n');
    let _ = fs::write(&keep, body);
}

/// 解析一段存档文本并把磁盘密文解成内存明文。返回 `(存档, 是否含旧版明文密钥)`。
fn decode_saved_at(p: &Path, raw: &str) -> crate::error::AppResult<(Saved, bool)> {
    let mut v = parse(raw)?;
    let mut legacy_plain = false;
    for (slot, name) in [(&mut v.ai_key, "ai_key"), (&mut v.tr_key, "tr_key")] {
        if slot.is_empty() {
            continue;
        }
        if slot.starts_with(SECRET_PREFIX) {
            match open_secret(slot) {
                Ok(plain) => *slot = plain,
                Err(e) => {
                    keep_unreadable_secret(p, name, slot);
                    crate::log_warn!(
                        "store",
                        "{name} 解密失败（可能换了 Windows 用户/机器），已忽略并保留密文：{e}"
                    );
                    *slot = String::new();
                }
            }
        } else {
            legacy_plain = true;
        }
    }
    Ok((v, legacy_plain))
}

fn isolate_bad(p: &Path, raw: &str, e: &str) -> PathBuf {
    let stamp = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(0);
    let bad = p.with_extension(format!("json.bad-{stamp}"));
    let _ = fs::write(&bad, raw);
    crate::log_warn!(
        "store",
        "state.json 解析失败（{e}），原档保留在 {}",
        bad.display()
    );
    bad
}

fn restore_main(p: &Path, raw: &str) {
    let tmp = p.with_extension("json.tmp");
    if fs::write(&tmp, raw).is_ok() {
        let _ = fs::rename(&tmp, p);
    }
}

/// 读档：先按版本迁移，再反序列化。
/// 主档解析失败**不静默丢掉用户数据**：原文件写成 `state.json.bad-<时间戳>` 留证，
/// 随后尝试从上一版 `state.json.bak` 恢复并修回主档。
pub fn load_from(p: &std::path::Path) -> Option<Saved> {
    let bak = p.with_extension("json.bak");
    let main_raw = fs::read_to_string(p).ok();
    let (v, legacy_plain) = match main_raw {
        Some(raw) => match decode_saved_at(p, &raw) {
            Ok(ok) => ok,
            Err(e) => {
                let msg = e.to_string();
                isolate_bad(p, &raw, &msg);
                let back_raw = fs::read_to_string(&bak).ok()?;
                match decode_saved_at(&bak, &back_raw) {
                    Ok((v, legacy)) => {
                        crate::log_info!("store", "已从上一版备份 {} 恢复存档", bak.display());
                        restore_main(p, &back_raw);
                        (v, legacy)
                    }
                    Err(be) => {
                        crate::log_warn!("store", "备份 {} 也无法解析：{be}", bak.display());
                        return None;
                    }
                }
            }
        },
        None => {
            // 主档不存在（首次启动或被杀毒软件误删）：有备份就先用备份恢复。
            let back_raw = fs::read_to_string(&bak).ok()?;
            match decode_saved_at(&bak, &back_raw) {
                Ok((v, legacy)) => {
                    crate::log_info!("store", "主档缺失，已从备份 {} 恢复存档", bak.display());
                    restore_main(p, &back_raw);
                    (v, legacy)
                }
                Err(be) => {
                    crate::log_warn!("store", "备份 {} 也无法解析：{be}", bak.display());
                    return None;
                }
            }
        }
    };
    if legacy_plain && cfg!(windows) {
        let dir = p.parent().unwrap_or_else(|| Path::new("."));
        match save_at(dir, &v) {
            Ok(()) => crate::log_info!("store", "已把旧版明文密钥迁移为 DPAPI 密文"),
            Err(e) => crate::log_warn!("store", "明文密钥迁移加密失败：{e}"),
        }
    }
    Some(v)
}

/// 年度榜单远程快照的本地缓存（GitHub Pages 刷新后下次启动优先读它）。
pub fn year_end_path() -> PathBuf {
    dir().join("year-end-lists.json")
}

/// 显式目录原子写年度榜单快照（写线程 / 单测用，不依赖全局路径）。
pub fn year_end_save_at(dir: &Path, raw: &str) -> crate::error::AppResult<()> {
    write_text_atomic(
        &dir.join("year-end-lists.json"),
        raw,
        ParentDir::CreateIfMissing,
    )
}

/// 电台目录在线补全增量的本地缓存（下次启动加载时合并到共享种子）。
pub fn radio_catalog_path() -> PathBuf {
    dir().join("radio-catalog-update.json")
}

pub fn radio_catalog_save_at(dir: &Path, raw: &str) -> crate::error::AppResult<()> {
    write_text_atomic(
        &dir.join("radio-catalog-update.json"),
        raw,
        ParentDir::CreateIfMissing,
    )
}

/// 在线完整电台目录本地缓存（App 不内置种子，首次启动联网拉取后落盘）。
pub fn radio_catalog_full_path() -> PathBuf {
    dir().join("radio-catalog-full.json")
}

pub fn radio_catalog_full_save_at(dir: &Path, raw: &str) -> crate::error::AppResult<()> {
    write_text_atomic(
        &dir.join("radio-catalog-full.json"),
        raw,
        ParentDir::CreateIfMissing,
    )
}

pub fn radio_catalog_full_version_path() -> PathBuf {
    dir().join("radio-catalog-full-version.json")
}

pub fn radio_catalog_full_version_save_at(dir: &Path, raw: &str) -> crate::error::AppResult<()> {
    write_text_atomic(
        &dir.join("radio-catalog-full-version.json"),
        raw,
        ParentDir::CreateIfMissing,
    )
}

/// 学习缓存 + 问答线程：`study-cache.json`（与 `state.json` 分离，见 `mt-core::study_store`）。
pub fn study_path() -> PathBuf {
    dir().join("study-cache.json")
}

/// 读学习缓存。解析失败按坏档处理（留 `.bad-<ts>`），返回空档 —— 缓存丢了只等于重算一次。
pub fn study_load() -> mt_core::study_store::StudyStore {
    let p = study_path();
    let Ok(raw) = fs::read_to_string(&p) else {
        return mt_core::study_store::StudyStore::default();
    };
    match mt_core::study_store::StudyStore::parse(&raw) {
        Ok(v) => v,
        Err(e) => {
            let stamp = now_stamp();
            let bad = p.with_extension(format!("json.bad-{stamp}"));
            let _ = fs::write(&bad, &raw);
            crate::log_warn!(
                "store",
                "study-cache.json 解析失败（{e}），原文保留在 {}",
                bad.display()
            );
            mt_core::study_store::StudyStore::default()
        }
    }
}

pub fn study_save(v: &mt_core::study_store::StudyStore) -> crate::error::AppResult<()> {
    study_save_at(&dir(), v)
}

/// 显式指定目录写学习缓存（写线程 / 单测用，不依赖全局路径）。
pub fn study_save_at(
    dir: &Path,
    v: &mt_core::study_store::StudyStore,
) -> crate::error::AppResult<()> {
    let _ = fs::create_dir_all(dir);
    let p = dir.join("study-cache.json");
    let tmp = p.with_extension("json.tmp");
    fs::write(&tmp, v.to_json())?;
    fs::rename(&tmp, p)?;
    Ok(())
}

fn now_stamp() -> u64 {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(0)
}

/// 节目页按需加载的完整 feed 本地缓存有效期（对齐真壳 IndexedDB XML 缓存的 6h）。
pub const SHOW_FEED_TTL: u64 = 6 * 3600;

#[derive(serde::Serialize, serde::Deserialize)]
struct ShowFeedFile {
    slug: String,
    fetched_at: u64,
    episodes: Vec<mt_core::models::Episode>,
}

fn show_feed_key(slug: &str) -> String {
    use std::hash::{Hash, Hasher};
    let mut h = std::collections::hash_map::DefaultHasher::new();
    slug.hash(&mut h);
    format!("{:016x}", h.finish())
}

/// 完整 feed 缓存文件：完整单集 JSON 单独存放，不把几百集塞进 `state.json`。
pub fn show_feed_save(slug: &str, eps: &[mt_core::models::Episode]) -> crate::error::AppResult<()> {
    show_feed_save_at(&dir(), slug, eps, now_stamp())
}

pub fn show_feed_save_at(
    dir: &Path,
    slug: &str,
    eps: &[mt_core::models::Episode],
    now: u64,
) -> crate::error::AppResult<()> {
    let sub = dir.join("show-feeds");
    let _ = fs::create_dir_all(&sub);
    let p = sub.join(format!("{}.json", show_feed_key(slug)));
    let tmp = p.with_extension("json.tmp");
    let doc = ShowFeedFile {
        slug: slug.to_string(),
        fetched_at: now,
        episodes: eps.to_vec(),
    };
    fs::write(&tmp, serde_json::to_string(&doc)?)?;
    fs::rename(&tmp, p)?;
    Ok(())
}

/// 启动时加载仍在有效期内的完整 feed 缓存；过期条目忽略（下次点按钮再拉）。
pub fn show_feeds_load_fresh() -> std::collections::HashMap<String, Vec<mt_core::models::Episode>> {
    show_feeds_load_at(&dir(), now_stamp())
}

pub fn show_feeds_load_at(
    dir: &Path,
    now: u64,
) -> std::collections::HashMap<String, Vec<mt_core::models::Episode>> {
    let mut out = std::collections::HashMap::new();
    let Ok(rd) = fs::read_dir(dir.join("show-feeds")) else {
        return out;
    };
    for entry in rd.flatten() {
        let p = entry.path();
        if p.extension().and_then(|e| e.to_str()) != Some("json") {
            continue;
        }
        let Ok(raw) = fs::read_to_string(&p) else {
            continue;
        };
        let Ok(doc) = serde_json::from_str::<ShowFeedFile>(&raw) else {
            crate::log_debug!("store", "show-feeds 缓存解析失败，忽略：{}", p.display());
            continue;
        };
        if now >= doc.fetched_at && now - doc.fetched_at <= SHOW_FEED_TTL && !doc.slug.is_empty() {
            out.insert(doc.slug, doc.episodes);
        }
    }
    out
}

pub fn save(v: &Saved) -> crate::error::AppResult<()> {
    save_at(&dir(), v)
}

/// 把一份存档处理成可落盘文本：内存明文密钥先用当前用户 DPAPI 加密。
fn sealed_json(v: &Saved) -> crate::error::AppResult<String> {
    let mut disk = v.clone();
    disk.ai_key = seal_secret(&disk.ai_key)?;
    disk.tr_key = seal_secret(&disk.tr_key)?;
    Ok(serde_json::to_string_pretty(&disk)?)
}

/// 显式指定目录原子写档（写线程 / 单测用，不依赖全局路径）。
pub fn save_at(dir: &Path, v: &Saved) -> crate::error::AppResult<()> {
    let _ = fs::create_dir_all(dir);
    let raw = sealed_json(v)?;
    let p = dir.join("state.json");
    let tmp = p.with_extension("json.tmp");
    fs::write(&tmp, &raw)?;
    let bak = p.with_extension("json.bak");
    // 备份的是「上一版主档」：只备份能解析的旧档（坏档/未来版本不覆盖已有好备份），
    // 并且把旧档里的明文密钥重新封成密文，绝不在 .bak 里留下旧版明文密钥。
    let mut backed = false;
    if let Ok(old) = fs::read_to_string(&p)
        && let Ok(prev) = parse(&old)
    {
        match sealed_json(&prev) {
            Ok(prev_raw) => {
                let _ = fs::write(&bak, prev_raw);
                backed = true;
            }
            Err(e) => crate::log_warn!("store", "上一版备份加密失败，保留旧备份：{e}"),
        }
    }
    if !backed && !bak.exists() {
        // 首次写档还没有上一版：至少留一份同版备份，坏档时也能回退。
        let _ = fs::write(&bak, &raw);
    }
    fs::rename(&tmp, &p)?;
    Ok(())
}

/// 导出给另一台设备的存档 JSON：剔除 DPAPI 密钥，避免把密文/凭据带出本机。
pub fn export_json(v: &Saved) -> crate::error::AppResult<String> {
    let mut out = v.clone();
    out.ai_key.clear();
    out.tr_key.clear();
    Ok(serde_json::to_string_pretty(&out)?)
}

/// 原子写文本时的父目录策略，避免调用点用裸布尔表达两种文件系统语义。
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum ParentDir {
    /// 父目录缺失即返回 IO 错误（保持导出 JSON 旧语义）。
    MustExist,
    /// 父目录缺失时自动创建（设置页文本导出）。
    CreateIfMissing,
}

fn atomic_tmp_candidate(path: &Path, pid: u32, index: u32) -> PathBuf {
    let name = path.file_name().and_then(|x| x.to_str()).unwrap_or("file");
    path.with_file_name(format!(".{name}.{pid}.{index}.tmp"))
}

/// 原子写文本：用进程/序号唯一的同目录临时文件写入后 rename，失败清理临时文件。
fn write_text_atomic(
    path: &Path,
    body: &str,
    parent_dir: ParentDir,
) -> crate::error::AppResult<()> {
    if parent_dir == ParentDir::CreateIfMissing
        && let Some(parent) = path.parent().filter(|p| !p.as_os_str().is_empty())
    {
        fs::create_dir_all(parent)?;
    }
    let pid = std::process::id();
    let mut tmp = None;
    for i in 0..100u32 {
        let cand = atomic_tmp_candidate(path, pid, i);
        match fs::OpenOptions::new()
            .write(true)
            .create_new(true)
            .open(&cand)
        {
            Ok(mut f) => {
                // 磁盘写失败难以在单测里稳定注入；失败即清理本次创建的临时文件。
                if let Err(e) = f.write_all(body.as_bytes()).and_then(|()| f.flush()) {
                    drop(f);
                    let _ = fs::remove_file(&cand);
                    return Err(e.into());
                }
                drop(f);
                tmp = Some(cand);
                break;
            }
            Err(e) if e.kind() == std::io::ErrorKind::AlreadyExists => continue,
            Err(e) => return Err(e.into()),
        }
    }
    let Some(tmp) = tmp else {
        return Err(crate::error::AppError::other("无法创建导出临时文件"));
    };
    if let Err(e) = fs::rename(&tmp, path) {
        let _ = fs::remove_file(&tmp);
        return Err(e.into());
    }
    Ok(())
}

/// 把导出 JSON 原子落盘到指定路径（IO 边界唯一出口；密钥不会导出）。
/// 缺失父目录时不自动创建，直接返回 IO 错误（保持旧契约）。
pub fn export_json_to(v: &Saved, path: &Path) -> crate::error::AppResult<()> {
    let raw = export_json(v)?;
    write_text_atomic(path, &raw, ParentDir::MustExist)
}

/// 读取用户选择的文本文件（OPML 等，设置页后台任务走这里）。
pub fn read_text_file(path: &Path) -> crate::error::AppResult<String> {
    Ok(fs::read_to_string(path)?)
}

/// 原子写文本文件：自动建父目录，先写同目录唯一 `.tmp` 再 rename。
pub fn write_text_file(path: &Path, body: &str) -> crate::error::AppResult<()> {
    write_text_atomic(path, body, ParentDir::CreateIfMissing)
}

/// 复制主题包资源到主题目录（源/目标都由调用方给出；自动建父目录）。
pub fn copy_theme_asset(src: &Path, dst: &Path) -> crate::error::AppResult<()> {
    if let Some(parent) = dst.parent() {
        fs::create_dir_all(parent)?;
    }
    fs::copy(src, dst)?;
    Ok(())
}

/// 文件字节数；读不到元信息按 0（设置页展示用，不让 UI 直接摸 `std::fs::metadata`）。
pub fn file_len(path: &Path) -> u64 {
    std::fs::metadata(path).map(|m| m.len()).unwrap_or(0)
}

/// 文件最后修改距今时长；文件不存在/不可读时为 `None`。
pub fn modified_age(path: &Path) -> Option<std::time::Duration> {
    std::fs::metadata(path)
        .and_then(|m| m.modified())
        .ok()
        .and_then(|t| t.elapsed().ok())
}

/// 批量写目录内相对路径文件（知识库导出）；返回成功写入的数量。
pub fn write_dir_files(dir: &Path, files: &[(String, String)]) -> usize {
    let mut ok = 0;
    for (rel, body) in files {
        let path = dir.join(rel);
        match write_text_file(&path, body) {
            Ok(()) => ok += 1,
            Err(e) => crate::log_warn!("store", "写入 {} 失败：{e}", path.display()),
        }
    }
    ok
}

/// 解析并合并另一台设备导出的 JSON：走统一版本迁移，尝试解开旧导出里的 DPAPI 密文
/// （跨机器解不开则丢弃并告警），再与本地存档按字段合并，绝不整档覆盖。
pub fn import_json(raw: &str, local: &Saved) -> crate::error::AppResult<Saved> {
    let mut incoming = parse(raw).map_err(|e| crate::error::AppError::other(e.to_string()))?;
    for (slot, name) in [
        (&mut incoming.ai_key, "ai_key"),
        (&mut incoming.tr_key, "tr_key"),
    ] {
        if slot.starts_with(SECRET_PREFIX) {
            match open_secret(slot) {
                Ok(plain) => *slot = plain,
                Err(e) => {
                    crate::log_warn!("store", "导入的 {name} 无法在本机解密，已忽略：{e}");
                    slot.clear();
                }
            }
        }
    }
    let mut merged = mt_core::store::merge_saved(local, &incoming);
    if merged.ai_key.is_empty() {
        merged.ai_key = incoming.ai_key;
    }
    if merged.tr_key.is_empty() {
        merged.tr_key = incoming.tr_key;
    }
    Ok(merged)
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 坏档：返回 None，并把原文留成 .bad-<ts>，而不是直接覆盖丢掉。
    #[test]
    fn secrets_are_encrypted_at_rest_and_roundtrip() {
        let dir = std::env::temp_dir().join(format!(
            "myt-secret-test-{}-{}",
            std::process::id(),
            now_stamp()
        ));
        let _ = fs::remove_dir_all(&dir);
        let p = dir.join("state.json");
        let s = Saved {
            ai_key: "sk-plaintext-secret-123456".into(),
            tr_key: "tr-plaintext-secret-abcdef".into(),
            ..Default::default()
        };
        save_at(&dir, &s).unwrap();
        let raw = fs::read_to_string(&p).unwrap();
        assert!(!raw.contains("sk-plaintext-secret-123456"));
        assert!(!raw.contains("tr-plaintext-secret-abcdef"));
        assert!(raw.contains(SECRET_PREFIX));
        if cfg!(windows) {
            let bak = fs::read_to_string(p.with_extension("json.bak")).unwrap();
            assert!(!bak.contains("sk-plaintext-secret-123456"));
            assert!(!bak.contains("tr-plaintext-secret-abcdef"));
            let back = load_from(&p).unwrap();
            assert_eq!(back.ai_key, "sk-plaintext-secret-123456");
            assert_eq!(back.tr_key, "tr-plaintext-secret-abcdef");
        }
        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn legacy_plaintext_secret_is_migrated_on_load() {
        let dir = std::env::temp_dir().join(format!(
            "myt-secret-migrate-{}-{}",
            std::process::id(),
            now_stamp()
        ));
        let _ = fs::remove_dir_all(&dir);
        fs::create_dir_all(&dir).unwrap();
        let p = dir.join("state.json");
        let s = Saved {
            ai_key: "sk-old-plaintext-key".into(),
            ..Default::default()
        };
        let legacy = serde_json::to_string_pretty(&s).unwrap();
        fs::write(&p, &legacy).unwrap();
        fs::write(p.with_extension("json.bak"), &legacy).unwrap();
        let back = load_from(&p).unwrap();
        assert_eq!(back.ai_key, "sk-old-plaintext-key");
        if cfg!(windows) {
            let raw = fs::read_to_string(&p).unwrap();
            let bak = fs::read_to_string(p.with_extension("json.bak")).unwrap();
            assert!(!raw.contains("sk-old-plaintext-key"), "落盘应已迁移为密文");
            assert!(raw.contains(SECRET_PREFIX));
            assert!(!bak.contains("sk-old-plaintext-key"), "旧备份不能留明文");
        }
        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn empty_state_dir_env_falls_back_to_default() {
        assert_eq!(
            resolve_dir(Some("".into()), Some("C:/LocalApp".into())),
            PathBuf::from("C:/LocalApp").join("myt-gpui")
        );
        assert_eq!(
            resolve_dir(Some("C:/custom".into()), Some("C:/LocalApp".into())),
            PathBuf::from("C:/custom")
        );
        assert_eq!(
            resolve_dir(None, Some("".into())),
            std::env::temp_dir().join("myt-gpui")
        );
    }

    /// 备份应保存上一版主档；主档坏掉时从 .bak 恢复并修回主档。
    #[test]
    fn backup_keeps_previous_and_recovers_bad_main() {
        let dir = std::env::temp_dir().join(format!(
            "myt-store-bak-{}-{}",
            std::process::id(),
            now_stamp()
        ));
        let _ = fs::remove_dir_all(&dir);
        let p = dir.join("state.json");
        let v1 = Saved {
            favorites: vec!["old".into()],
            ..Default::default()
        };
        save_at(&dir, &v1).unwrap();
        let v2 = Saved {
            favorites: vec!["new".into()],
            ..Default::default()
        };
        save_at(&dir, &v2).unwrap();
        let bak = p.with_extension("json.bak");
        let bak_saved = parse(&fs::read_to_string(&bak).unwrap()).unwrap();
        assert_eq!(
            bak_saved.favorites,
            vec!["old".to_string()],
            "备份应为上一版"
        );
        assert_eq!(load_from(&p).unwrap().favorites, vec!["new".to_string()]);

        fs::write(&p, "{ 坏档").unwrap();
        let recovered = load_from(&p).expect("主档坏掉时应从 .bak 恢复");
        assert_eq!(recovered.favorites, vec!["old".to_string()]);
        // 主档已修回可解析状态，坏档原文也保留了
        let repaired = parse(&fs::read_to_string(&p).unwrap()).unwrap();
        assert_eq!(repaired.favorites, vec!["old".to_string()]);
        let bad_count = fs::read_dir(&dir)
            .unwrap()
            .filter_map(|e| e.ok())
            .filter(|e| {
                e.file_name()
                    .to_string_lossy()
                    .starts_with("state.json.bad-")
            })
            .count();
        assert_eq!(bad_count, 1);
        let _ = fs::remove_dir_all(&dir);
    }

    /// DPAPI 解不开的密文要留 sidecar，后续 autosave 写回空 Key 也不能把它弄丢。
    #[test]
    fn unreadable_ciphertext_is_kept_beside_state() {
        let dir = std::env::temp_dir().join(format!(
            "myt-store-kept-{}-{}",
            std::process::id(),
            now_stamp()
        ));
        let _ = fs::remove_dir_all(&dir);
        fs::create_dir_all(&dir).unwrap();
        let p = dir.join("state.json");
        let s = Saved {
            v: SCHEMA,
            ai_key: "dpapi:v1:zz".into(),
            favorites: vec!["x".into()],
            ..Default::default()
        };
        fs::write(&p, serde_json::to_string_pretty(&s).unwrap()).unwrap();
        let loaded = load_from(&p).unwrap();
        assert!(loaded.ai_key.is_empty(), "解不开的 Key 不应直接当明文用");
        assert_eq!(loaded.favorites, vec!["x".to_string()]);
        let keep = fs::read_to_string(p.with_extension("json.secrets-kept")).unwrap();
        assert!(keep.contains("ai_key\tdpapi:v1:zz"), "{keep}");
        // 模拟之后一次自动写档把内存态空 Key 写回主档：sidecar 仍在
        save_at(&dir, &loaded).unwrap();
        let keep2 = fs::read_to_string(p.with_extension("json.secrets-kept")).unwrap();
        assert!(keep2.contains("ai_key\tdpapi:v1:zz"));
        let _ = fs::remove_dir_all(&dir);
    }

    /// 从 `.bak` 恢复且密钥解不开时，密文应留在主档的 `state.json.secrets-kept`。
    #[test]
    fn backup_with_unreadable_secret_uses_main_sidecar_name() {
        let dir = std::env::temp_dir().join(format!(
            "myt-store-bak-secret-{}-{}",
            std::process::id(),
            now_stamp()
        ));
        let _ = fs::remove_dir_all(&dir);
        fs::create_dir_all(&dir).unwrap();
        let p = dir.join("state.json");
        let bak = p.with_extension("json.bak");
        let s = Saved {
            v: SCHEMA,
            ai_key: "dpapi:v1:zz".into(),
            favorites: vec!["bak-only".into()],
            ..Default::default()
        };
        fs::write(&bak, serde_json::to_string_pretty(&s).unwrap()).unwrap();
        let recovered = load_from(&p).expect("主档缺失时应从 .bak 恢复");
        assert_eq!(recovered.favorites, vec!["bak-only".to_string()]);
        assert!(recovered.ai_key.is_empty());
        let keep = fs::read_to_string(p.with_extension("json.secrets-kept")).unwrap();
        assert!(keep.contains("ai_key\tdpapi:v1:zz"), "{keep}");
        assert!(
            !dir.join("state.json.json.secrets-kept").exists(),
            "不能拼出重复 .json 的 sidecar 名"
        );
        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn broken_doc_is_quarantined() {
        let dir = std::env::temp_dir().join(format!("myt-store-test-{}", std::process::id()));
        let _ = fs::create_dir_all(&dir);
        let p = dir.join("state.json");
        fs::write(&p, "{ 这不是 json ").unwrap();
        assert!(load_from(&p).is_none());
        let kept: Vec<_> = fs::read_dir(&dir)
            .unwrap()
            .filter_map(|e| e.ok())
            .filter(|e| {
                e.file_name()
                    .to_string_lossy()
                    .starts_with("state.json.bad-")
            })
            .collect();
        assert_eq!(kept.len(), 1, "坏档必须留一份原文");
        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn export_strips_secrets_and_import_merges() {
        let local = Saved {
            favorites: vec!["a".into()],
            ai_key: "local-key".into(),
            ..Default::default()
        };
        let remote = Saved {
            favorites: vec!["b".into()],
            ai_key: "sk-remote-secret".into(),
            tr_key: "tr-remote-secret".into(),
            ..Default::default()
        };
        let exported = export_json(&remote).unwrap();
        assert!(!exported.contains("sk-remote-secret"));
        assert!(!exported.contains("tr-remote-secret"));
        let merged = import_json(&exported, &local).unwrap();
        assert_eq!(
            merged.favorites,
            vec!["a".to_string(), "b".to_string()],
            "同步应合并而不是覆盖本地收藏"
        );
        assert_eq!(merged.ai_key, "local-key", "本地密钥不能被导入覆盖");
        assert!(merged.tr_key.is_empty(), "未提供的远端密钥不应凭空出现");
        // 旧版导出里可能带另一台机器的 DPAPI 密文：解不开就丢弃，不能当明文 Key 用。
        let old = r#"{"v":4,"ai_key":"dpapi:v1:00ff","favorites":["c"]}"#;
        let merged_old = import_json(old, &local).unwrap();
        assert_eq!(merged_old.ai_key, "local-key");
        assert!(merged_old.favorites.iter().any(|x| x == "c"));
    }

    #[test]
    fn export_json_to_writes_file_without_secrets() {
        let dir = std::env::temp_dir().join(format!("myt-export-test-{}", std::process::id()));
        let _ = fs::remove_dir_all(&dir);
        fs::create_dir_all(&dir).unwrap();
        let path = dir.join("export.json");
        fs::write(&path, "stale").unwrap();
        let saved = Saved {
            favorites: vec!["a".into()],
            ai_key: "sk-secret".into(),
            tr_key: "tr-secret".into(),
            ..Default::default()
        };
        export_json_to(&saved, &path).unwrap();
        let text = fs::read_to_string(&path).unwrap();
        assert!(text.contains("\"favorites\""));
        assert!(!text.contains("stale"));
        assert!(!text.contains("sk-secret"));
        assert!(!text.contains("tr-secret"));
        assert!(
            fs::read_dir(&dir).unwrap().all(|e| !e
                .unwrap()
                .file_name()
                .to_string_lossy()
                .ends_with(".tmp")),
            "临时文件应已 rename 掉"
        );
        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn text_file_helpers_roundtrip_and_batch_write() {
        let dir = std::env::temp_dir().join(format!("myt-textio-test-{}", std::process::id()));
        let _ = fs::remove_dir_all(&dir);
        let path = dir.join("nested").join("notes.opml");
        write_text_file(&path, "first").unwrap();
        assert_eq!(read_text_file(&path).unwrap(), "first");
        write_text_file(&path, "second").unwrap();
        assert_eq!(read_text_file(&path).unwrap(), "second");
        assert!(
            fs::read_dir(dir.join("nested")).unwrap().all(|e| !e
                .unwrap()
                .file_name()
                .to_string_lossy()
                .ends_with(".tmp"))
        );
        let opml = dir.join("same.opml");
        let tsv = dir.join("same.tsv");
        write_text_file(&opml, "o").unwrap();
        write_text_file(&tsv, "t").unwrap();
        assert_eq!(read_text_file(&opml).unwrap(), "o");
        assert_eq!(read_text_file(&tsv).unwrap(), "t");
        let files = vec![
            ("MyTranscript/a.md".to_string(), "# A".to_string()),
            ("MyTranscript/sub/b.md".to_string(), "# B".to_string()),
        ];
        assert_eq!(write_dir_files(&dir, &files), 2);
        assert_eq!(
            read_text_file(&dir.join("MyTranscript/sub/b.md")).unwrap(),
            "# B"
        );
        // 父路径被同名文件占住时该条失败，其余条目继续写出并如实计数。
        fs::write(dir.join("blocker"), "x").unwrap();
        let files = vec![
            ("blocker/x.md".to_string(), "# fail".to_string()),
            ("MyTranscript/c.md".to_string(), "# C".to_string()),
        ];
        assert_eq!(write_dir_files(&dir, &files), 1);
        assert_eq!(
            read_text_file(&dir.join("MyTranscript/c.md")).unwrap(),
            "# C"
        );
        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn atomic_write_cleans_tmp_when_rename_fails() {
        let dir = std::env::temp_dir().join(format!("myt-atomic-test-{}", std::process::id()));
        let _ = fs::remove_dir_all(&dir);
        let target = dir.join("occupied");
        fs::create_dir_all(&target).unwrap();
        assert!(write_text_file(&target, "body").is_err());
        assert!(
            fs::read_dir(&dir).unwrap().all(|e| !e
                .unwrap()
                .file_name()
                .to_string_lossy()
                .ends_with(".tmp")),
            "失败的写入不应残留临时文件"
        );
        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn export_json_to_keeps_parent_must_exist_semantics() {
        let dir = std::env::temp_dir().join(format!("myt-export-parent-{}", std::process::id()));
        let _ = fs::remove_dir_all(&dir);
        fs::create_dir_all(&dir).unwrap();
        let missing = dir.join("missing");
        let path = missing.join("export.json");
        assert!(export_json_to(&Saved::default(), &path).is_err());
        assert!(!missing.exists(), "导出 JSON 不应自动创建缺失父目录");
        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn atomic_write_retries_when_first_tmp_name_is_taken() {
        let dir = std::env::temp_dir().join(format!("myt-atomic-retry-{}", std::process::id()));
        let _ = fs::remove_dir_all(&dir);
        fs::create_dir_all(&dir).unwrap();
        let path = dir.join("retry.opml");
        let occupied = atomic_tmp_candidate(&path, std::process::id(), 0);
        fs::write(&occupied, "other").unwrap();
        write_text_file(&path, "body").unwrap();
        assert_eq!(read_text_file(&path).unwrap(), "body");
        assert_eq!(read_text_file(&occupied).unwrap(), "other");
        assert!(
            fs::read_dir(&dir).unwrap().all(|e| {
                let p = e.unwrap().path();
                p == occupied || p.extension().and_then(|x| x.to_str()) != Some("tmp")
            }),
            "除预占文件外不应残留临时文件"
        );
        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn atomic_writes_with_same_stem_keep_content_and_leave_no_tmp() {
        use std::sync::{Arc, Barrier};

        let dir = std::env::temp_dir().join(format!("myt-atomic-race-{}", std::process::id()));
        let _ = fs::remove_dir_all(&dir);
        fs::create_dir_all(&dir).unwrap();
        for round in 0..20 {
            let opml = dir.join(format!("same{round}.opml"));
            let tsv = dir.join(format!("same{round}.tsv"));
            let barrier = Arc::new(Barrier::new(2));
            let (t_barrier, main_barrier) = (barrier.clone(), barrier);
            let a_path = opml.clone();
            let t = std::thread::spawn(move || {
                t_barrier.wait();
                write_text_file(&a_path, "opml-body").unwrap();
            });
            main_barrier.wait();
            write_text_file(&tsv, "tsv-body").unwrap();
            t.join().unwrap();
            assert_eq!(read_text_file(&opml).unwrap(), "opml-body");
            assert_eq!(read_text_file(&tsv).unwrap(), "tsv-body");
        }
        assert!(
            fs::read_dir(&dir).unwrap().all(|e| !e
                .unwrap()
                .file_name()
                .to_string_lossy()
                .ends_with(".tmp"))
        );
        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn atomic_writes_to_same_path_never_fail_or_mix_content() {
        use std::sync::{Arc, Barrier};

        let dir = std::env::temp_dir().join(format!("myt-atomic-samepath-{}", std::process::id()));
        let _ = fs::remove_dir_all(&dir);
        fs::create_dir_all(&dir).unwrap();
        for round in 0..20 {
            let target = dir.join(format!("ep{round}.json"));
            let barrier = Arc::new(Barrier::new(2));
            let (t_barrier, main_barrier) = (barrier.clone(), barrier);
            let t_path = target.clone();
            let t = std::thread::spawn(move || {
                t_barrier.wait();
                write_text_file(&t_path, "AAAA").unwrap();
            });
            main_barrier.wait();
            write_text_file(&target, "BBBB").unwrap();
            t.join().unwrap();
            let got = read_text_file(&target).unwrap();
            assert!(
                got == "AAAA" || got == "BBBB",
                "并发写同一路径后内容必须是某次完整写入，实际：{got:?}"
            );
        }
        assert!(
            fs::read_dir(&dir).unwrap().all(|e| !e
                .unwrap()
                .file_name()
                .to_string_lossy()
                .ends_with(".tmp"))
        );
        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn show_feed_cache_roundtrip_and_expires() {
        let dir = std::env::temp_dir().join(format!("myt-feedcache-test-{}", std::process::id()));
        let _ = fs::remove_dir_all(&dir);
        let ep = mt_core::models::Episode {
            id: "g1".into(),
            show: "Show".into(),
            slug: "99%-invisible".into(),
            title: "Ep".into(),
            date: "11月9日".into(),
            stamp: (2026, 11, 9),
            seconds: 120,
            desc: String::new(),
            audio_url: "https://cdn.example/a.mp3".into(),
            transcript_url: String::new(),
            persons: Vec::new(),
            video_url: String::new(),
            alternates: Vec::new(),
            chapters: Vec::new(),
            chapters_url: String::new(),
        };
        let t0 = 1_700_000_000u64;
        show_feed_save_at(&dir, "99%-invisible", std::slice::from_ref(&ep), t0).unwrap();
        let fresh = show_feeds_load_at(&dir, t0 + 60);
        assert_eq!(fresh.get("99%-invisible").map(|v| v.len()), Some(1));
        assert_eq!(fresh["99%-invisible"][0].audio_url, ep.audio_url);
        // 超过 6h 有效期：不再命中，下次进节目页会重新提供「加载全部单集」
        let stale = show_feeds_load_at(&dir, t0 + SHOW_FEED_TTL + 1);
        assert!(stale.is_empty());
        let _ = fs::remove_dir_all(&dir);
    }
}
