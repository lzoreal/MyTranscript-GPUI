//! 本机插件目录的 IO 服务：导入、打开目录、扫描与示例插件生成。
//!
//! 设置页只发意图与展示结果，不再直接 `std::fs` / `std::process::Command`。

use std::path::{Path, PathBuf};

pub fn dir() -> PathBuf {
    crate::store::dir().join("plugins")
}

pub fn scan() -> Vec<String> {
    let mut v: Vec<String> = std::fs::read_dir(dir())
        .map(|rd| {
            rd.filter_map(|e| e.ok())
                .map(|e| e.file_name().to_string_lossy().to_string())
                .filter(|n| n.ends_with(".json") || n.ends_with(".js") || n.ends_with(".css"))
                .collect()
        })
        .unwrap_or_default();
    v.sort();
    v
}

/// 把用户选择的目录里的插件文件复制进本机插件目录，返回 (复制数, 目录内文件总数)。
pub fn import_from(src: &Path) -> Result<(usize, usize), String> {
    let files: Vec<String> = std::fs::read_dir(src)
        .map(|rd| {
            rd.filter_map(|e| e.ok())
                .map(|e| e.file_name().to_string_lossy().to_string())
                .filter(|n| n.ends_with(".json") || n.ends_with(".js") || n.ends_with(".css"))
                .collect()
        })
        .map_err(|e| format!("读取插件目录失败：{e}"))?;
    let dst = dir();
    std::fs::create_dir_all(&dst).map_err(|e| format!("创建插件目录失败：{e}"))?;
    let mut copied = 0;
    for f in files.iter() {
        if std::fs::copy(src.join(f), dst.join(f)).is_ok() {
            copied += 1;
        }
    }
    Ok((copied, scan().len()))
}

/// 确保插件目录存在并交给系统文件管理器打开。
pub fn open_dir() -> Result<PathBuf, String> {
    let d = dir();
    std::fs::create_dir_all(&d).map_err(|e| format!("创建插件目录失败：{e}"))?;
    std::process::Command::new("explorer")
        .arg(&d)
        .spawn()
        .map_err(|e| format!("打开插件目录失败：{e}"))?;
    Ok(d)
}

/// 写入官方示例插件 `search-echo`（走原子写）。
pub fn write_sample() -> Result<(), String> {
    let d = dir().join("search-echo");
    let manifest = "{\n  \"id\": \"search-echo\",\n  \"name\": \"搜索回显示例\",\n  \"version\": \"0.1.0\",\n  \"description\": \"官方示例插件：把当前搜索词显示在页面顶部。\",\n  \"author\": \"MyTranscript\",\n  \"enabled\": false,\n  \"apiVersion\": \"2.2\",\n  \"permissions\": [\"ui.dom\"],\n  \"main\": \"main.js\"\n}\n";
    let main = "// MyTranscript 示例插件：入口文件\nmodule.exports = { activate() {} };\n";
    crate::store::write_text_file(&d.join("plugin.json"), manifest)
        .and_then(|()| crate::store::write_text_file(&d.join("main.js"), main))
        .map_err(|e| format!("生成示例插件失败（插件目录不可写）：{e}"))
}
