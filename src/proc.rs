//! 子进程启动统一入口：Windows 下控制台程序（cmd / powershell / ffmpeg / python）
//! 不传 `CREATE_NO_WINDOW` 会闪黑窗，并抢走当前前台焦点。

use std::ffi::OsStr;
use std::process::Command;

#[cfg(windows)]
const CREATE_NO_WINDOW: u32 = 0x0800_0000;

/// 启动一个不弹控制台窗口的子进程；非 Windows 等价于 `Command::new`。
pub fn hidden(program: impl AsRef<OsStr>) -> Command {
    let mut cmd = Command::new(program);
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        cmd.creation_flags(CREATE_NO_WINDOW);
    }
    cmd
}

/// 找 PowerShell 解释器：先绝对路径，再退回 PATH。
pub fn powershell() -> std::ffi::OsString {
    if let Some(root) = std::env::var_os("SystemRoot") {
        let p = std::path::PathBuf::from(root)
            .join("System32")
            .join("WindowsPowerShell")
            .join("v1.0")
            .join("powershell.exe");
        if p.is_file() {
            return p.into_os_string();
        }
    }
    "powershell".into()
}
