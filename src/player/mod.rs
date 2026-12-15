//! 播放器覆盖层、底部浮层、单集页。
use crate::app::AppState;
use gpui::prelude::*;
mod adspanel;
mod askpanel;
mod chapters;
mod drawer_episodes;
mod drawer_tools;
mod episode;
mod episode_console;
mod live;
mod overlay;
mod p20panel;
mod reader_full;
mod reader_page;
mod reader_top;
mod sheet;
mod sheet_arms_a;
mod sheet_arms_b;
mod studysheet;
mod typesheet;
mod wordpanel;

impl AppState {}

pub(crate) fn trim_num(v: f32) -> String {
    let s = format!("{:.2}", v);
    let s = s.trim_end_matches('0').trim_end_matches('.').to_string();
    s
}
