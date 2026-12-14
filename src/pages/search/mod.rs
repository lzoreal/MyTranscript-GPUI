//! 搜索：检索台与结果页共用同一份命中缓存。

use super::*;
use crate::app::{AppState, Page, short};
use crate::data::Episode;
use crate::icons;
use crate::theme::{Kind, Palette};
use crate::ui::{self};
use gpui::{Div, IntoElement, KeyDownEvent, div, px, rgba};

mod page_search;
mod search_console;
