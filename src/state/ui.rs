//! 状态分层的第三块：**会话 UI**（不落盘、随窗口销毁）。
//!
//! 页面/浮层/焦点/草稿/几何快照都在这里。判断标准：
//! **关窗再开就不该保留**的东西 → `Ui`；要保留 → `prefs` / `library`。

use gpui::{FocusHandle, ScrollHandle};

use crate::app::{Page, Sheet};
use crate::form::Field;

/// 查词面板的一次会话（真壳 `#wordPanel` + `wordCurrent`）。
/// `at` 是这个词在时间轴上的起点，有值时标题行给一个「本词 12:45」胶囊，点了跳播。
#[derive(Clone, Debug, PartialEq)]
pub struct WordPanel {
    pub word: String,
    pub at: Option<f64>,
    pub state: WordState,
}

#[derive(Clone, Debug, PartialEq)]
pub enum WordState {
    Loading,
    Ready(crate::word::Entry),
    Failed(String),
}

pub struct Ui {
    // —— 路由与浮层 ——
    pub page: Page,
    pub sheet: Option<Sheet>,
    /// 动画世代：页面/浮层/toast 每次「换内容」自增，充当 `with_animation` 的 element id。
    /// 元素重新 mount 才重播一次入场动画；同一浮层开着期间不会反复播。
    pub page_gen: u64,
    pub page_last: Page,
    pub sheet_gen: u64,
    pub sheet_last: Option<Sheet>,
    pub toast_gen: u64,
    pub toast_last: Option<String>,
    pub player_open: bool,
    pub float_open: bool,
    pub tab: usize,
    pub set_sec: usize,
    pub toast: Option<String>,
    pub toast_hide_at: Option<std::time::Instant>,

    // —— 发现 / 搜索 / 电台的页内 tab ——
    pub disc_sort: u8,
    pub disc_sub: u8,
    pub disc_tab: u8,
    pub disc_cat: u8,
    pub disc_q: String,
    pub radio_tab: u8,
    pub search_tab: u8,
    pub query: String,
    pub search_hits: Vec<crate::feed::Hit>,
    pub searching: bool,
    pub search_err: Option<String>,
    pub t_first: bool,

    // —— 输入与焦点 ——
    pub field_focus: Option<Field>,
    pub field_sel: (usize, usize),
    pub field_box: Option<(f32, f32)>,
    pub field_rect: Option<(f32, f32, f32, f32)>,
    pub field_family: &'static str,
    pub field_marked: Option<(usize, usize)>,
    pub field_scroll: f32,
    pub field_anchor: usize,
    pub field_drag: Option<Field>,
    pub field_handle: FocusHandle,
    pub caret: usize,
    pub focus: FocusHandle,
    pub keys: FocusHandle,

    // —— 设置页下拉 ——
    pub sel_menu: Option<(u8, f32, f32)>,
    pub sel_rect: Option<(f32, f32, f32, f32)>,

    // —— 查词面板（真壳 `#wordPanel`）——
    pub word: Option<WordPanel>,

    // —— 草稿（笔记 / RSS / 列表 / 电台）——
    pub note_title: String,
    pub note_body: String,
    pub note_field: u8,
    pub note_show: String,
    pub note_show_open: bool,
    pub history_clear: bool,
    pub feed_url: String,
    pub pl_name: String,
    pub st_name: String,
    pub st_url: String,

    // —— 窗口几何 ——
    pub scroll: ScrollHandle,
    pub win_box: (f32, f32, f32, f32),
    pub narrow: bool,
    pub content_w: f32,
    pub page_w: f32,
}

impl Ui {
    pub fn new(cx: &mut gpui::App) -> Self {
        Self {
            page: Page::Home,
            sheet: None,
            page_gen: 0,
            page_last: Page::Home,
            sheet_gen: 0,
            sheet_last: None,
            toast_gen: 0,
            toast_last: None,
            player_open: false,
            float_open: false,
            tab: 0,
            set_sec: 0,
            toast: None,
            toast_hide_at: None,

            disc_sort: 0,
            disc_sub: 0,
            disc_tab: 0,
            disc_cat: 0,
            disc_q: String::new(),
            radio_tab: 0,
            search_tab: 0,
            query: String::new(),
            search_hits: Vec::new(),
            searching: false,
            search_err: None,
            t_first: false,

            field_focus: None,
            field_sel: (0, 0),
            field_box: None,
            field_rect: None,
            field_family: "Inter",
            field_marked: None,
            field_scroll: 0.,
            field_anchor: 0,
            field_drag: None,
            field_handle: cx.focus_handle(),
            caret: 0,
            focus: cx.focus_handle(),
            keys: cx.focus_handle(),

            sel_menu: None,
            sel_rect: None,
            word: None,

            note_title: String::new(),
            note_body: String::new(),
            note_field: 0,
            note_show: String::new(),
            note_show_open: false,
            history_clear: false,
            feed_url: String::new(),
            pl_name: String::new(),
            st_name: String::new(),
            st_url: String::new(),

            scroll: ScrollHandle::new(),
            win_box: (0., 0., crate::layout::WIN_W, crate::layout::WIN_H),
            narrow: false,
            content_w: crate::layout::CONTENT_W,
            page_w: crate::layout::CONTENT_W,
        }
    }
}
