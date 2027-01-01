//! 探针环境变量（`MYT_*`）的唯一入口。
//!
//! 为什么要单独一层：这些变量只服务截图/验收脚本（`tools/snap.ps1`、`tools/gate.mjs`、
//! `tools/verify.ps1`），不是产品配置。散在各模块里会有两个后果——谁读了哪些变量一眼看不清，
//! 想整体关掉（比如发布构建）也无处下手。现在统统走这里：
//!
//! - `probe::var("MYT_PAGE")` → `Option<String>`
//! - `probe::on("MYT_PAUSE")` → 变量存在即真（脚本里习惯写 `MYT_PAUSE=1`）
//! - `probe::num("MYT_SEC")` → 解析成数字，脏值当没设
//!
//! 约定：只传字面量名，便于将来加一条「`MYT_*` 只能出现在这层」的静态检查。

use std::str::FromStr;

/// 变量存在就返回原值（空串也算设了，和 `env::var` 一致）。
pub fn var(name: &str) -> Option<String> {
    std::env::var(name).ok()
}

/// 非 UTF-8 路径类变量（`MYT_STATE_DIR` 等）用这个，避免 to_string_lossy 改写路径。
pub fn var_os(name: &str) -> Option<std::ffi::OsString> {
    std::env::var_os(name)
}

/// 变量存在即为真。脚本里写 `MYT_PAUSE=1`、`MYT_PAUSE=` 都算开。
pub fn on(name: &str) -> bool {
    var(name).is_some()
}

/// 明确的开关语义：`1/true/on/yes` 为真，`0/false/off/no` 为假，其它（含未设）返回 `None`。
pub fn flag(name: &str) -> Option<bool> {
    match var(name)?.trim().to_ascii_lowercase().as_str() {
        "1" | "true" | "on" | "yes" => Some(true),
        "0" | "false" | "off" | "no" => Some(false),
        _ => None,
    }
}

/// 解析成数字；解析不了就当没设（脚本里手抖写错值时不要 panic）。
pub fn num<T: FromStr>(name: &str) -> Option<T> {
    var(name)?.trim().parse::<T>().ok()
}
