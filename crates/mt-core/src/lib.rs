//! MyTranscript 领域核心：**不依赖 GPUI、不做网络与文件 IO**。
//!
//! 这一层是「事实」：节目/单集/电台的数据形状、存档 schema 与迁移、纯格式化算法。
//! 它必须能在没有窗口、没有网络的环境里被单独测试：
//!
//! ```powershell
//! cargo test -p mt-core
//! ```
//!
//! 约束（CI 会检查）：
//! - 只允许 `std` / `serde` / `serde_json`；
//! - 禁止 `use gpui`、`ureq`、`std::fs`、全局可变状态；
//! - 新增字段先加 `#[serde(default)]`，语义变化必须升 [`store::SCHEMA`]。

pub mod adscan;
pub mod ai_extra;
pub mod ask;
pub mod audio_plugins;
pub mod carousel;
pub mod catalog;
pub mod chapters;
pub mod crossask;
pub mod excerpt;
pub mod hash;
pub mod kb;
pub mod llm;
pub mod lyrics;
pub mod mcp;
pub mod mindmap;
pub mod models;
pub mod overview;
pub mod portable;
pub mod practice;
pub mod radio_edit;
pub mod rules;
pub mod speaker;
pub mod store;
pub mod study;
pub mod study_ai;
pub mod study_store;
pub mod text;
pub mod theme;
pub mod time;
pub mod transcript;
pub mod year_end;

pub use catalog::{Catalog, clock, duration_label, relative_day};
pub use models::{CustomItem, CustomShow, Episode, Hit, Rank, Show, Station};
pub use rules::{
    RuleCtx, RuleSort, RuleStatus, ShowGroup, SmartRule, apply_rule, next_in_same_show,
};
pub use store::{
    AdEdit, Bookmark, EXCERPT_MAX, Excerpt, PlItemSaved, PlaylistSaved, SCHEMA, Saved,
};
pub use study::{Stats, Study, VocabItem};
pub use study_store::{AskStore, Cache, Entry, StudyStore, Turn};
