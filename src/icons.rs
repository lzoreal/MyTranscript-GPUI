//! 描边图标：24×24 网格、stroke-width 1.9、圆角端点，全部 `currentColor`，
//! 由 `text_color()` 着色 —— 与站点 `.nav-ico` / `.brand-mark svg` 同一套几何。

use gpui::{Rgba, Styled, Svg, px, svg};

const fn wrap(body: &'static str) -> &'static str {
    body
}

pub const HOME: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M4 10.6 12 4l8 6.6"/><path d="M6.2 9.7v8.8a1.6 1.6 0 0 0 1.6 1.6h8.4a1.6 1.6 0 0 0 1.6-1.6V9.7"/><path d="M9.6 20v-5.2h4.8v5.2" fill="currentColor" fill-opacity=".14" stroke="currentColor"/></svg>"#;
pub const LIBRARY: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><rect x="3.5" y="4" width="7.2" height="7.2" rx="2"/><rect x="13.3" y="4" width="7.2" height="7.2" rx="2" fill="currentColor" fill-opacity=".12" stroke="currentColor"/><rect x="3.5" y="12.8" width="7.2" height="7.2" rx="2"/><rect x="13.3" y="12.8" width="7.2" height="7.2" rx="2"/></svg>"#;
pub const FOLDER: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M3.5 8.3a2.3 2.3 0 0 1 2.3-2.3h4l2.1 2.2h6.3A2.3 2.3 0 0 1 20.5 8v8.4a2.3 2.3 0 0 1-2.3 2.3H5.8a2.3 2.3 0 0 1-2.3-2.3z"/><path d="M4 9.4h16.3" fill="currentColor" fill-opacity=".1" stroke="currentColor"/></svg>"#;
pub const DOWNLOAD: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="8.2"/><path d="M12 7.5v7.1M8.8 11.8 12 15l3.2-3.2"/><path d="M8.7 17.4h6.6"/></svg>"#;
pub const COMPASS: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M11.8 3.6c.6 4.5 2.3 6.2 6.8 6.8-4.5.6-6.2 2.3-6.8 6.8-.6-4.5-2.3-6.2-6.8-6.8 4.5-.6 6.2-2.3 6.8-6.8z" fill="currentColor" fill-opacity=".86" stroke="currentColor"/><circle cx="18.4" cy="18.1" r="1.4" fill="currentColor" stroke="none"/></svg>"#;
pub const RADIO: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><rect x="3.4" y="8.6" width="17.2" height="11.4" rx="2.6" fill="currentColor" fill-opacity=".08" stroke="currentColor"/><path d="M6.4 8.6 16.8 4.4"/><circle cx="8.6" cy="14.4" r="2.6" fill="currentColor" fill-opacity=".22" stroke="currentColor"/><path d="M13.6 12.6h4.2M13.6 16.2h4.2"/></svg>"#;
pub const SEARCH: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><circle cx="10.8" cy="10.8" r="6.3" fill="currentColor" fill-opacity=".07" stroke="currentColor"/><path d="M15.5 15.5 20 20"/><circle cx="10.8" cy="10.8" r="2.1" fill="currentColor" fill-opacity=".2" stroke="none"/></svg>"#;
pub const INBOX: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M4 6.2a2 2 0 0 1 2-2h12a2 2 0 0 1 2 2v11.6a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2z"/><path d="M4 13.2h4.3l1.4 2h4.6l1.4-2H20"/><circle cx="18.7" cy="5.6" r="1.5" fill="currentColor" stroke="none"/></svg>"#;
pub const LIST: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M4 6h.01M4 12h.01M4 18h.01"/><path d="M8.5 6h11.5M8.5 12h11.5M8.5 18h11.5"/></svg>"#;
pub const HISTORY: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M5 8.2A7.8 7.8 0 1 1 4.3 13"/><path d="M5 4.8v3.6h3.6"/><path d="M12 7.6v4.7l3 1.8"/><circle cx="12" cy="12" r="1" fill="currentColor" stroke="none"/></svg>"#;
pub const CHART: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><rect x="3.6" y="10" width="4" height="7" rx="1.6" fill="currentColor" fill-opacity=".1" stroke="currentColor"/><rect x="10" y="6.2" width="4" height="10.8" rx="1.6" fill="currentColor" fill-opacity=".24" stroke="currentColor"/><rect x="16.4" y="12.4" width="4" height="4.6" rx="1.6" fill="currentColor" fill-opacity=".1" stroke="currentColor"/></svg>"#;
pub const STAR: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M12 4l2.4 5 5.6.8-4 3.9 1 5.5-5-2.7-5 2.7 1-5.5-4-3.9 5.6-.8z" fill="currentColor" fill-opacity=".12" stroke="currentColor"/></svg>"#;
pub const NOTE: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M4 20l4.2-1.1L19.6 7.5l-3.1-3.1L5.1 15.8z"/><path d="M14.4 6.5l3.1 3.1"/></svg>"#;
pub const HEADPHONES: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M3.8 13.8v-1.8a8.2 8.2 0 0 1 16.4 0v1.8"/><path d="M3.7 13.2h3.2v6.2h-1.4a1.8 1.8 0 0 1-1.8-1.8zM20.3 13.2h-3.2v6.2h1.4a1.8 1.8 0 0 0 1.8-1.8z" fill="currentColor" fill-opacity=".12" stroke="currentColor"/></svg>"#;
pub const SETTINGS: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M4 7.2h16M4 12h16M4 16.8h16"/><circle cx="9" cy="7.2" r="2.1" fill="currentColor" fill-opacity=".16" stroke="currentColor"/><circle cx="15.2" cy="12" r="2.1" fill="currentColor" fill-opacity=".16" stroke="currentColor"/><circle cx="8" cy="16.8" r="2.1" fill="currentColor" fill-opacity=".16" stroke="currentColor"/></svg>"#;
pub const PANEL: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><rect x="3.5" y="4" width="17" height="16" rx="1.5"/><path d="M9.2 4v16"/></svg>"#;
/// 真壳 `.brand-mark svg`：带三根声纹的对话气泡（所有主题的品牌标共用同一几何）。
pub const BRAND: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M6.2 4h11.6A2.2 2.2 0 0 1 20 6.2v7.9a2.2 2.2 0 0 1-2.2 2.2h-6.4l-4.9 3.5v-3.5H6.2A2.2 2.2 0 0 1 4 14.1V6.2A2.2 2.2 0 0 1 6.2 4z"/><path d="M8.4 8.2v3.6M12 6.8v6.4M15.6 8.2v3.6"/></svg>"#;
pub const PLAY: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="currentColor" stroke="none"><path d="M8 5.2v13.6L19.2 12z"/></svg>"#;
pub const PAUSE: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="currentColor" stroke="none"><rect x="6.5" y="5" width="3.6" height="14" rx="1"/><rect x="13.9" y="5" width="3.6" height="14" rx="1"/></svg>"#;
pub const BACK15: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M3.8 12a8.2 8.2 0 1 0 2.7-6.1"/><path d="M3.8 4.2V9h4.8"/><path d="M9.6 14.6h2.2M9.8 10.2h2v1.4h-2"/></svg>"#;
pub const FWD30: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M20.2 12a8.2 8.2 0 1 1-2.7-6.1"/><path d="M20.2 4.2V9h-4.8"/><path d="M9.4 14.6h1.9M9.5 10.2h2.1"/></svg>"#;
pub const MORE: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round"><path d="M6 12h.01M12 12h.01M18 12h.01"/></svg>"#;
pub const X: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round"><path d="M6 6l12 12M18 6 6 18"/></svg>"#;
/// 真壳 `#studyBtn` 的图标：方框 + 两行横线（`M4 5h16v14H4zM8 9h8M8 13h5`）
pub const STUDY: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><rect x="4" y="5" width="16" height="14" rx="1"/><path d="M8 9h8M8 13h5"/></svg>"#;
pub const CHECK: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M5 12.4 10 17.4 19 6.6"/></svg>"#;
pub const PLUS: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round"><path d="M12 5v14M5 12h14"/></svg>"#;
pub const CHEVRON_DOWN: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M6 9.4 12 15.4 18 9.4"/></svg>"#;
pub const CHEVRON_LEFT: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M14.6 6 8.6 12l6 6"/></svg>"#;
pub const CHEVRON_RIGHT: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M9.4 6l6 6-6 6"/></svg>"#;
/// 回车键（搜索药丸右侧的「开始搜索」语义，替掉会被读成翻页的 chevron）
pub const ENTER: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M19.5 5v6.4a2.6 2.6 0 0 1-2.6 2.6H5.2"/><path d="M9.4 9.6 5.2 14l4.2 4.4"/></svg>"#;
pub const SHARE: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M12 3.6v10.2"/><path d="M8 7.6 12 3.6l4 4"/><path d="M5 14v5.4a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1V14"/></svg>"#;
/// 真壳 `i-theme`：半明半暗的圆（顶栏「切换主题」按钮）
pub const THEME: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="8.1" fill="currentColor" fill-opacity=".08" stroke="currentColor"/><path d="M12 3.9v16.2"/><path d="M12 4.2a7.8 7.8 0 0 0 0 15.6z" fill="currentColor" stroke="none" opacity=".32"/><circle cx="16.1" cy="8.2" r="1.1" fill="currentColor" stroke="none"/></svg>"#;
pub const SUN: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="4"/><path d="M12 2.6v2M12 19.4v2M2.6 12h2M19.4 12h2M5.4 5.4l1.4 1.4M17.2 17.2l1.4 1.4M5.4 18.6l1.4-1.4M17.2 6.8l1.4-1.4"/></svg>"#;
pub const MOON: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M19.4 14.2A7.8 7.8 0 0 1 9.8 4.6a7.8 7.8 0 1 0 9.6 9.6z"/><path d="M14.6 4.4h4.2l-4.2 4.4h4.2"/></svg>"#;
/// 原型 `i-queue`：三行 + 右侧播放箭头（播放器「队列」芯片）
pub const QUEUE: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M4 7.5h9M4 12h9M4 16.5h6"/><path d="M17 8.8v7l5-3.5z" fill="currentColor" fill-opacity=".88" stroke="currentColor"/></svg>"#;
pub const BOOKMARK: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M6.2 3.8h11.6v16.4l-5.8-4-5.8 4z" fill="currentColor" fill-opacity=".13" stroke="currentColor"/></svg>"#;
pub const TEXT: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M3.6 19 8.8 5.2 14 19"/><path d="M5.6 14.4h6.4"/><path d="M15.4 19l3-7.6 3 7.6"/><path d="M16.4 16.6h4"/></svg>"#;
pub const GAUGE: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M4.2 17.4a8.4 8.4 0 1 1 15.6 0"/><path d="M12 13.2 15.8 9.6"/></svg>"#;
pub const SPEAKER: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M4 9.6h3.4L12 5.4v13.2L7.4 14.4H4z"/><path d="M15.4 9.2a4 4 0 0 1 0 5.6"/></svg>"#;
pub const TRASH: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M4 6.8h16"/><path d="M9.4 6.8V4h5.2v2.8"/><path d="M6.4 6.8 7.4 20h9.2l1-13.2"/></svg>"#;
pub const WAVES: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round"><path d="M3 12h2M7.4 8v8M11.8 5v14M16.2 9v6M20.6 11v2"/></svg>"#;
pub const GLOBE: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="9"/><path d="M3 12h18"/><path d="M12 3c2.8 3.2 2.8 14.8 0 18"/><path d="M12 3c-2.8 3.2-2.8 14.8 0 18"/></svg>"#;
pub const DRAG: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round"><path d="M9 6h.01M15 6h.01M9 12h.01M15 12h.01M9 18h.01M15 18h.01"/></svg>"#;
pub const REFRESH: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M20 12a8 8 0 1 1-2.4-5.7"/><path d="M20 4v5h-5"/></svg>"#;
/// 官方 dock 的上一集 / 下一集（`M6 5v14M18 6l-8 6 8 6z` 同几何）
pub const SKIP_PREV: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="currentColor" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"><path d="M6 5v14"/><path d="M18 6l-8 6 8 6z"/></svg>"#;
/// 官方 console 顶栏右侧两颗：ⓘ 与「滑杆」筛选
pub const INFO: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="9"/><path d="M12 11v6"/><path d="M12 7.6h.01"/></svg>"#;
/// 真壳自绘标题栏的三颗窗钮：最小化 / 最大化 / 关闭
pub const WIN_MIN: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round"><path d="M5 12h14"/></svg>"#;
pub const WIN_MAX: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linejoin="round"><rect x="6" y="6" width="12" height="12"/></svg>"#;
/// 已最大化窗口的还原图标：两个错位的圆角方框（与 Windows 桌面壳 restore 一致）。
pub const WIN_RESTORE: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><rect x="8.5" y="8.5" width="10" height="10" rx="1.2"/><path d="M6 15.5V7.2A1.2 1.2 0 0 1 7.2 6h8.3"/><path d="M5.5 8.5v8.3A1.2 1.2 0 0 0 6.7 18h6.8"/></svg>"#;
/// 真壳 `data-win="mini"`：两片叠放的圆角方框（打开桌面迷你窗 / 悬浮字幕窗）。
pub const WIN_MINI: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><rect x="4" y="9" width="11" height="11" rx="1.6"/><path d="M8.5 9V6.2A1.2 1.2 0 0 1 9.7 5h8.1A1.2 1.2 0 0 1 19 6.2v8.1a1.2 1.2 0 0 1-1.2 1.2H15"/></svg>"#;
pub const SLIDERS: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M4 7h10M18 7h2M4 17h4M12 17h8"/><circle cx="16" cy="7" r="2"/><circle cx="10" cy="17" r="2"/></svg>"#;

pub const SKIP_NEXT: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="currentColor" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"><path d="M18 5v14"/><path d="M6 6l8 6-8 6z"/></svg>"#;

pub const UPLOAD: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M12 16V4M7.5 8.5 12 4l4.5 4.5"/><path d="M5 20h14"/></svg>"#;

/// 首页在播卡右上角全屏按钮（真壳 `.tile-full`，四角取景框）。
pub const EXPAND: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M9 4H4v5M15 4h5v5M9 20H4v-5M15 20h5v-5"/></svg>"#;

/// 缓冲指示旋转弧：整圈 22% 轨道 + 顶部 90° 高亮弧（真壳 `.playbtn .spin` / `.spinbadge i`）
pub const SPIN: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.8" stroke-linecap="round"><circle cx="12" cy="12" r="8" opacity=".22"/><path d="M12 4a8 8 0 0 1 8 8"/></svg>"#;

pub fn icon(name: &str, size: f32, color: Rgba) -> Svg {
    let body = match name {
        "home" => HOME,
        "library" => LIBRARY,
        "folder" => FOLDER,
        "download" => DOWNLOAD,
        "upload" => UPLOAD,
        "compass" => COMPASS,
        "radio" => RADIO,
        "search" => SEARCH,
        "inbox" => INBOX,
        "list" => LIST,
        "queue" => QUEUE,
        "history" => HISTORY,
        "chart" => CHART,
        "star" => STAR,
        "note" => NOTE,
        "headphones" => HEADPHONES,
        "settings" => SETTINGS,
        "panel" => PANEL,
        "brand" => BRAND,
        "play" => PLAY,
        "pause" => PAUSE,
        "back15" => BACK15,
        "fwd30" => FWD30,
        "more" => MORE,
        "x" => X,
        "study" => STUDY,
        "check" => CHECK,
        "plus" => PLUS,
        "chevron_down" => CHEVRON_DOWN,
        "chevron_left" => CHEVRON_LEFT,
        "chevron_right" => CHEVRON_RIGHT,
        "enter" => ENTER,
        "share" => SHARE,
        "theme" => THEME,
        "sun" => SUN,
        "moon" => MOON,
        "text" => TEXT,
        "gauge" => GAUGE,
        "bookmark" => BOOKMARK,
        "speaker" => SPEAKER,
        "trash" => TRASH,
        "waves" => WAVES,
        "globe" => GLOBE,
        "drag" => DRAG,
        "refresh" => REFRESH,
        "skip_prev" => SKIP_PREV,
        "skip_next" => SKIP_NEXT,
        "info" => INFO,
        "sliders" => SLIDERS,
        "win_min" => WIN_MIN,
        "win_max" => WIN_MAX,
        "win_restore" => WIN_RESTORE,
        "win_mini" => WIN_MINI,
        "expand" => EXPAND,
        "spin" => SPIN,
        _ => wrap(""),
    };
    svg().data(body.as_bytes()).size(px(size)).text_color(color)
}
