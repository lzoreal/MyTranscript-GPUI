//! AI 学英语的**动作层**：当前句分析、问答、整集总结、章节与金句，以及它们的缓存读写。
//!
//! 每个动作都是「查缓存 → 置忙 → 起线程 → 回主线程由 tick 收结果」四步，
//! 和 `tr_prime` / `transcribe_current` 同一套范式。页面只读 `ui.study_ai`。
//!
//! 缓存（`mt-core::study_store`）与真壳 `studyCache` 同构：
//!
//! - 当前句：`cur:<epId>:<ci>:<hash>`，命中就直接显示，不再发请求；
//! - 整集：`ep:<epId>` 存**完整**结果（`data.version == 4` 才算完整），
//!   `ep:<epId>:partial` 存断点（`sig` + `chunks` + `done`），换模型/换口径自动作废；
//! - 问答线程：`mt-core::study_store::AskStore`，按集分线程、每集 16 轮。
//!
//! 为什么 `sig` 里要塞模型和口径版本：换模型或改提示词后，旧结果不该再被当成
//! 「已缓存」——真壳把 `ads-v1` / `phrases-v1` 也拼进签名，就是这个意思。
//!
//! 目录分工（每个文件一个「屏」，动作与缓存都跟着屏走）：
//!
//! | 文件 | 负责 |
//! | --- | --- |
//! | `config.rs` | 模型名 / 就绪判定 / 请求签名 / 当前句缓存键 |
//! | `current.rs` | 「当前句分析」屏 |
//! | `ask.rs` | 「问答」屏（含线程落盘） |
//! | `episode.rs` | 「整集总结」屏（断点续做 + 复制总结） |
//! | `quote.rs` | 金句卡片（预览 / 复制文字 / 下载 PNG） |
//! | `extra.rs` | 「章节」「金句」两屏（分块生成） |

use mt_core::study_ai::{self, Episode};

mod ask;
mod config;
mod current;
mod episode;
mod extra;
mod quote;

/// 毫秒时间戳（缓存淘汰排序用）。
pub(crate) fn now_ms() -> u64 {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_millis() as u64)
        .unwrap_or(0)
}

/// 整集结果的缓存形状有两种：
/// - 真壳（也是我们现在写盘的形状）：扁平，`version` 与 `summary`/`topics`/… 同层；
/// - 早期我们自己写的：`{"version":4,"ep":{…}}`。
///   读一律走这里，旧档不用迁移，下次写盘自动变成扁平。
fn episode_from_data(d: &serde_json::Value) -> Option<Episode> {
    let v = d.get("ep").cloned().unwrap_or_else(|| d.clone());
    serde_json::from_value(v).ok()
}

/// 整集数据里「主题数」当作进度分母的兜底（缓存命中时用）。
fn ep_topics_total(ep: &Episode) -> usize {
    // 完整缓存的 done/total 只影响进度文案；用 3 块口径与真壳一致。
    let _ = ep;
    study_ai::EPISODE_CHUNKS
}
