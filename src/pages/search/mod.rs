//! 搜索：检索台与结果页共用同一份命中缓存。
//!
//! 这里的 `use` 是**模块对外面**：两个子模块只写 `use super::*`，靠这一层取符号。
//! 所以本文件允许「导入了但自己没直接用」，改动时不要按 unused 警告删。
#![allow(unused_imports)]

use super::*;
use crate::app::{AppState, Page, short};
use crate::data::Episode;
use crate::icons;
use crate::theme::{Kind, Palette};
use crate::ui::{self};
use gpui::{Div, IntoElement, KeyDownEvent, div, px, rgba};

mod page_search;
mod search_console;
