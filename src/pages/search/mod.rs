//! 搜索：检索台与结果页共用同一份命中缓存。
//!
//! 子模块各自显式导入所用符号；这里只保留 `use super::*` 接住 pages 层的公共件，
//! 不再把整份导入表堆在父模块里靠 `allow(unused_imports)` 压警告。

use super::*;

mod page_search;
mod search_console;
