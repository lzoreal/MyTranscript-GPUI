//! 构建脚本：把应用图标编进 `app.exe` 的 Windows 资源。
//!
//! 桌面快捷方式（`IconLocation = app.exe,0`）、任务栏与 Alt-Tab 都读 exe 的 ICON 资源；
//! 不嵌的话全是系统默认空白图标。图标本身与真壳同源（`assets/app.ico`）。
//!
//! 只依赖系统自带的 Windows SDK `rc.exe`（不引第三方 crate，离线可编）；
//! 找不到 SDK 时打一条 warning 跳过，不让别的机器/CI 因缺工具链编不过。

use std::path::{Path, PathBuf};
use std::process::Command;

fn main() {
    println!("cargo:rerun-if-changed=build.rs");
    println!("cargo:rerun-if-changed=assets/app.ico");
    #[cfg(windows)]
    embed_icon();
}

#[cfg(windows)]
fn embed_icon() {
    let manifest = PathBuf::from(std::env::var_os("CARGO_MANIFEST_DIR").unwrap_or_default());
    let ico = manifest.join("assets").join("app.ico");
    if !ico.is_file() {
        println!("cargo:warning=缺少 assets/app.ico，跳过 exe 图标嵌入");
        return;
    }
    let Some(rc) = find_rc() else {
        println!("cargo:warning=未找到 Windows SDK rc.exe，跳过 exe 图标嵌入");
        return;
    };
    let out = PathBuf::from(std::env::var_os("OUT_DIR").unwrap_or_default());
    // rc.exe 认正斜杠；反斜杠在 .rc 字符串里会被当转义吃掉
    let ico_fwd = ico.to_string_lossy().replace('\\', "/");
    let rc_file = out.join("app.rc");
    let res_file = out.join("app.res");
    if std::fs::write(&rc_file, format!("1 ICON \"{}\"\n", ico_fwd)).is_err() {
        println!("cargo:warning=写 app.rc 失败，跳过 exe 图标嵌入");
        return;
    }
    let status = Command::new(&rc)
        .arg("/nologo")
        .arg("/fo")
        .arg(&res_file)
        .arg(&rc_file)
        .status();
    match status {
        Ok(s) if s.success() && res_file.is_file() => {
            // 只给 app 这个 bin 链接资源，别把图标塞进 sharesmoke / at
            println!("cargo:rustc-link-arg-bin=app={}", res_file.display());
        }
        _ => println!("cargo:warning=rc.exe 编译图标资源失败，跳过 exe 图标嵌入"),
    }
}

/// 找 rc.exe：先 PATH，再扫 Windows Kits 的安装目录（按版本号从高到低）。
#[cfg(windows)]
fn find_rc() -> Option<PathBuf> {
    if let Some(paths) = std::env::var_os("PATH") {
        for dir in std::env::split_paths(&paths) {
            let c = dir.join("rc.exe");
            if c.is_file() {
                return Some(c);
            }
        }
    }
    let kits = [
        r"C:\Program Files (x86)\Windows Kits\10\bin",
        r"C:\Program Files\Windows Kits\10\bin",
    ];
    let mut dirs: Vec<PathBuf> = Vec::new();
    for k in kits {
        if let Ok(rd) = std::fs::read_dir(k) {
            for e in rd.flatten() {
                let x64 = e.path().join("x64");
                if x64.join("rc.exe").is_file() {
                    dirs.push(x64);
                }
            }
        }
    }
    // 版本目录名形如 10.0.26100.0：按数字段排序取最新
    dirs.sort_by_key(|p| ver_key(p));
    dirs.pop().map(|d| d.join("rc.exe"))
}

#[cfg(windows)]
fn ver_key(p: &Path) -> Vec<u32> {
    p.parent()
        .and_then(|v| v.file_name())
        .and_then(|s| s.to_str())
        .map(|s| s.split('.').filter_map(|x| x.parse::<u32>().ok()).collect())
        .unwrap_or_default()
}
