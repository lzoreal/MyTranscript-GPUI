//! 剪贴板：Windows 直写 Win32 剪贴板（Unicode，无子进程、不卡主线程、不闪黑窗）；
//! 失败时才退回隐藏的 PowerShell/clip。

/// 把文本写进系统剪贴板；成功返回 true。
pub fn set_text(text: &str) -> bool {
    #[cfg(windows)]
    if win32::set_text(text) {
        return true;
    }
    fallback(text)
}

/// 读系统剪贴板里的文本；剪贴板打不开或没有文本时返回 None。
pub fn get_text() -> Option<String> {
    #[cfg(windows)]
    {
        win32::get_text()
    }
    #[cfg(not(windows))]
    {
        None
    }
}

#[cfg(windows)]
mod win32 {
    use std::ptr;
    use std::time::Duration;
    use windows_sys::Win32::Foundation::GlobalFree;
    use windows_sys::Win32::System::DataExchange::{
        CloseClipboard, EmptyClipboard, GetClipboardData, OpenClipboard, SetClipboardData,
    };
    use windows_sys::Win32::System::Memory::{
        GMEM_MOVEABLE, GlobalAlloc, GlobalLock, GlobalSize, GlobalUnlock,
    };

    const CF_UNICODETEXT: u32 = 13;

    pub fn set_text(text: &str) -> bool {
        // SAFETY: 只调用 Win32 剪贴板/全局内存 API；所有指针均来自对应分配函数并成对释放。
        unsafe {
            let mut opened = false;
            for _ in 0..8 {
                if OpenClipboard(ptr::null_mut()) != 0 {
                    opened = true;
                    break;
                }
                // 另一个进程短暂占用剪贴板：等几毫秒再试，不阻塞 UI 线程做长等待。
                std::thread::sleep(Duration::from_millis(4));
            }
            if !opened {
                return false;
            }
            let mut ok = false;
            let wide: Vec<u16> = text.encode_utf16().chain(std::iter::once(0)).collect();
            let bytes = wide.len() * std::mem::size_of::<u16>();
            let h = GlobalAlloc(GMEM_MOVEABLE, bytes);
            if !h.is_null() {
                let p = GlobalLock(h) as *mut u16;
                if !p.is_null() {
                    ptr::copy_nonoverlapping(wide.as_ptr(), p, wide.len());
                    GlobalUnlock(h);
                    if EmptyClipboard() != 0 {
                        if !SetClipboardData(CF_UNICODETEXT, h).is_null() {
                            // 所有权已交给系统，不能再 GlobalFree。
                            ok = true;
                        } else {
                            GlobalFree(h);
                        }
                    } else {
                        GlobalFree(h);
                    }
                } else {
                    GlobalFree(h);
                }
            }
            CloseClipboard();
            ok
        }
    }

    /// 读剪贴板里的 CF_UNICODETEXT；失败/非文本返回 None。
    pub fn get_text() -> Option<String> {
        // SAFETY: 只调用 Win32 剪贴板/全局内存 API，Open 与 Close 成对，
        // GetClipboardData 返回的句柄归系统所有（只读、不释放），GlobalLock 后必 Unlock。
        unsafe {
            let mut opened = false;
            for _ in 0..8 {
                if OpenClipboard(ptr::null_mut()) != 0 {
                    opened = true;
                    break;
                }
                std::thread::sleep(Duration::from_millis(4));
            }
            if !opened {
                return None;
            }
            let mut out = None;
            let h = GetClipboardData(CF_UNICODETEXT);
            if !h.is_null() {
                let p = GlobalLock(h) as *const u16;
                if !p.is_null() {
                    let units_len = (GlobalSize(h) / 2) as usize;
                    let mut units = Vec::with_capacity(units_len.min(1 << 20));
                    for i in 0..units_len {
                        let u = *p.add(i);
                        if u == 0 {
                            break;
                        }
                        units.push(u);
                    }
                    GlobalUnlock(h);
                    out = Some(String::from_utf16_lossy(&units));
                }
            }
            CloseClipboard();
            out
        }
    }
}

#[cfg(not(windows))]
fn fallback(_text: &str) -> bool {
    false
}

#[cfg(windows)]
fn fallback(text: &str) -> bool {
    use std::io::Write;
    use std::sync::atomic::{AtomicU64, Ordering};
    static SEQ: AtomicU64 = AtomicU64::new(0);
    // 原生路径失败才走这里：PowerShell 读 UTF-8 临时文件写入 Unicode 剪贴板；
    // 临时文件名带进程号 + 序号，避免并发复制互相覆盖。
    let seq = SEQ.fetch_add(1, Ordering::Relaxed);
    let tmp = std::env::temp_dir().join(format!("myt-clip-{}-{seq}.txt", std::process::id()));
    if std::fs::write(&tmp, text).is_ok() {
        let p = tmp.to_string_lossy().replace('\'', "''");
        let script = format!("Set-Clipboard -Value (Get-Content -Raw -Encoding UTF8 '{p}')");
        let ok = crate::proc::hidden("powershell")
            .args([
                "-NoProfile",
                "-NonInteractive",
                "-WindowStyle",
                "Hidden",
                "-Command",
                &script,
            ])
            .stdout(std::process::Stdio::null())
            .stderr(std::process::Stdio::null())
            .status()
            .map(|s| s.success())
            .unwrap_or(false);
        let _ = std::fs::remove_file(&tmp);
        if ok {
            return true;
        }
    }
    // 最后兜底 cmd clip（只保证 ASCII 可用）
    if let Ok(mut child) = crate::proc::hidden("cmd")
        .args(["/C", "clip"])
        .stdin(std::process::Stdio::piped())
        .stdout(std::process::Stdio::null())
        .stderr(std::process::Stdio::null())
        .spawn()
    {
        if let Some(mut stdin) = child.stdin.take() {
            let _ = stdin.write_all(text.as_bytes());
        }
        return child.wait().map(|s| s.success()).unwrap_or(false);
    }
    false
}
