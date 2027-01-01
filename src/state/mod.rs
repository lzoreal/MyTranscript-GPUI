//! 状态分层：把 `AppState` 的字段按**生命周期与落盘边界**收进子结构。
//!
//! - `prefs`：用户偏好，可落盘，跨窗口存活；
//! - `library`：内容库（目录/队列/订阅/收藏/笔记），部分落盘，可脱离窗口构造；
//! - `ui` / `rt`：会话与运行时状态（下一步迁移，见 `docs/adr/0002-appstate-domains.md`）。

pub mod library;
pub mod prefs;
pub mod runtime;
pub mod ui;
