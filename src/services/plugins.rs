//! 本机插件目录的 IO 服务：只保留目录定位与打开。
//!
//! 桌面版不加载/不执行第三方插件包或 JS 脚本；内置插件开关走设置页的模块偏好，
//! 这里不再提供导入、扫描或生成示例等没有执行端的入口。

use std::path::PathBuf;

pub fn dir() -> PathBuf {
    crate::store::dir().join("plugins")
}

/// 确保插件目录存在并交给系统文件管理器打开（仅供查看与清理本机文件）。
pub fn open_dir() -> Result<PathBuf, String> {
    let d = dir();
    std::fs::create_dir_all(&d).map_err(|e| format!("创建插件目录失败：{e}"))?;
    std::process::Command::new("explorer")
        .arg(&d)
        .spawn()
        .map_err(|e| format!("打开插件目录失败：{e}"))?;
    Ok(d)
}
