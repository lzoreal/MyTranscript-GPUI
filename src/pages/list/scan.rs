//! 本地文件、下载、视频集这几类「列表型」页面。

use super::super::*;
use crate::app::{AppState, Page, short};
use crate::data::{Episode, clock, duration_label};
use crate::icons;
use crate::theme::{Kind, Palette};
use crate::ui::{self};
use gpui::{AnyElement, Div, FontWeight, IntoElement, div, px, rgba};

impl AppState {
    pub(in crate::pages) fn scan_audio(dir: &std::path::Path, depth: u32, out: &mut Vec<(String, u64)>) {
        if depth == 0 {
            return;
        }
        let Ok(rd) = std::fs::read_dir(dir) else {
            return;
        };
        for e in rd.flatten() {
            let path = e.path();
            if path.is_dir() {
                Self::scan_audio(&path, depth - 1, out);
                continue;
            }
            let ext = path
                .extension()
                .and_then(|x| x.to_str())
                .unwrap_or("")
                .to_lowercase();
            if matches!(
                ext.as_str(),
                "mp3" | "m4a" | "aac" | "wav" | "flac" | "ogg" | "opus"
            ) {
                let size = e.metadata().map(|m| m.len()).unwrap_or(0);
                out.push((path.to_string_lossy().to_string(), size));
            }
        }
    }

}
