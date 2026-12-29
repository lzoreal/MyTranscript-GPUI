//! MyTranscript 移动端共享 Rust 内核（Android / iOS 薄壳经 JNI / FFI 调用）。
//!
//! 与桌面端 `MyTranscript` 共用 [`mt_core`] 这一层「事实」：模型、存档 schema、广告扫描、
//! 纯格式化算法都来自 `mt-core`；这个 crate 只补移动端外壳需要的纯逻辑入口：
//! 文字稿解析 / 检索 / 学习卡片 / 阅读排版 / 广告区间桥接 / 本集问答 / 摘录本 / 精听四步 /
//! 同步快照 / 播客 RSS 解析 / 主题 schema 校验与解析。
//!
//! 约束：只允许 `std` / `serde` / `serde_json` / `regex` / `mt-core`；不做 IO、不碰 UI、不引平台库
//! （JNI 桥在 `mt-mobile-jni`）。所有函数可在宿主 `cargo test -p mt-mobile` 直接跑。

pub mod adscan;
pub mod ask;
pub mod excerpt;
pub mod intensive;
pub mod opml;
pub mod podcast;
pub mod reader;
pub mod rules;
pub mod safe_names;
pub mod search;
pub mod study;
pub mod sync;
pub mod theme;
pub mod transcript;

/// 内核 ABI 版本：Kotlin `RustCore` 加载 .so 后校验，不一致就回退纯 Kotlin 实现。
pub const ABI: u32 = 1;

/// 内核自报信息（JNI `nativeBuildInfo` 返回的 JSON）。
pub fn build_info() -> serde_json::Value {
    serde_json::json!({
        "abi": ABI,
        "crate": env!("CARGO_PKG_VERSION"),
        "storeSchema": mt_core::SCHEMA,
        "modules": ["transcript", "search", "study", "reader", "adscan", "rules", "opml", "ask", "excerpt", "intensive", "sync", "podcast", "safeNames", "theme"],
    })
}
