//! 收件箱 / 收藏 / 书签 / 笔记 / 模式 / 统计 六个次级页面。
//!
//! 按「页面族」拆成四个子模块，每个都只往 `AppState` 上挂 impl 块；
//! 子模块之间不互相调用，共享的 `con_head/con_empty` 在 `pages/mod.rs`。

mod console;
mod modes;
mod modes_parts;
mod pages_a;
mod pages_b;
mod stats;
