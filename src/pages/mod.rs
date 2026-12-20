//! 各页面：首页 / 播客库 / 发现 / 电台 / 搜索 / 队列 / 历史 / 统计 / 收藏 / 笔记 / 模式 / 设置 / 单集。

use crate::app::{AppState, Page};
use crate::theme::Palette;
use crate::ui::{self};
use gpui::prelude::*;
use gpui::{AnyElement, Div, FontWeight, IntoElement, Window, div, px};

mod bites;
mod common;
mod discover;
mod excerpts;
mod history;
mod home;
mod inbox;
mod library;
mod list;
mod queue;
mod search;

// 页面通用件（card_shell / empty_card / DragGhost…）在 pages 这一层就地可见：
// 子模块用 `use super::*` 拿；这里只做私有引入，不对外重导出（`pub(crate) use` 会
// 因为 `pub(super)` 可见性不够而报「glob import 没导出任何东西」）。
use common::*;

/// 播控台 / 报纸的「机器读数」用小号等宽。
pub const MONO: &str = "Consolas";

/// 真壳报头用「12月13日星期日」，这里按 UTC+8 手算，避免为一行日期再拉一个依赖。
pub(crate) fn cn_today() -> String {
    let secs = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(0) as i64
        + 8 * 3600;
    let days = secs.div_euclid(86_400);
    let z = days + 719_468;
    let era = if z >= 0 { z } else { z - 146_096 } / 146_097;
    let doe = z - era * 146_097;
    let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365;
    let y = yoe + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = doy - (153 * mp + 2) / 5 + 1;
    let m = if mp < 10 { mp + 3 } else { mp - 9 };
    let y = if m <= 2 { y + 1 } else { y };
    let _ = y;
    let wd = (days + 4).rem_euclid(7);
    let names = ["日", "一", "二", "三", "四", "五", "六"];
    format!("{}月{}日星期{}", m, d, names[wd as usize])
}

/// 文字稿里是否含关键词（大小写不敏感，英文原文与中文译文都算）
fn doc_has(doc: Option<&crate::transcript::Doc>, q: &str) -> bool {
    let Some(doc) = doc else { return false };
    let q = q.to_lowercase();
    doc.cues.iter().any(|c| {
        c.en.to_lowercase().contains(&q)
            || c.zh
                .as_deref()
                .map(|z| z.to_lowercase().contains(&q))
                .unwrap_or(false)
    })
}

impl AppState {
    /// 页内搜索框（收藏 / 历史 / 模块开关共用）：外观与播客库筛选条一致。
    pub(super) fn filter_bar(
        &mut self,
        p: &Palette,
        field: crate::form::Field,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let focused = self.ui.field_focus() == Some(field);
        let has_value = !self.field_value(field).is_empty();
        let inner = self.input_row_bare_grow(p, field, 32., cx);
        div()
            .flex()
            .items_center()
            .gap(px(8.))
            .h(px(34.))
            .px(px(11.))
            .mb(px(12.))
            .border_1()
            .border_color(if focused { p.accent } else { p.line })
            .rounded(p.r(8.))
            .bg(p.panel)
            .cursor_text()
            .child(crate::icons::icon("search", 13., p.muted))
            .child(inner)
            .when(has_value, |d| {
                d.child(
                    div()
                        .id("filter-clear")
                        .size(px(22.))
                        .flex_none()
                        .flex()
                        .items_center()
                        .justify_center()
                        .rounded(p.r(4.))
                        .cursor_pointer()
                        .hover(|s| s.bg(p.wash()))
                        .tooltip(crate::ui::tip("清空搜索"))
                        .child(crate::icons::icon("x", 11., p.muted))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.field_mut(field).clear();
                            *this.ui.field_sel_mut() = (0, 0);
                            cx.notify();
                        })),
                )
            })
            .on_mouse_down(
                gpui::MouseButton::Left,
                cx.listener(move |this, _, window, cx| {
                    *this.ui.field_focus_mut() = Some(field);
                    let handle = this.ui.field_handle().clone();
                    window.focus(&handle, cx);
                    cx.stop_propagation();
                    cx.notify();
                }),
            )
    }

    pub fn page_body(
        &mut self,
        p: &Palette,
        window: &mut Window,
        cx: &mut gpui::Context<Self>,
    ) -> AnyElement {
        // 页面模块在设置里被关闭后，即使仍停在/绕过 `go()` 落到该页，也只显示关闭说明，
        // 不再把整页内容画出来（与模块文案「关闭后整页一起隐藏」一致）。
        let cur = self.ui.page();
        if let Some(m) = AppState::page_module(&cur)
            && !self.module_on(m)
        {
            let key = crate::settings::canonical_module(m);
            let name = crate::settings::PAGE_MODULES
                .iter()
                .find(|(id, _, _)| *id == key)
                .map(|(_, n, _)| *n)
                .unwrap_or("该模块");
            let card = div()
                .flex()
                .flex_col()
                .gap(px(8.))
                .max_w(px(520.))
                .child(
                    div()
                        .text_size(px(18.))
                        .font_weight(FontWeight::SEMIBOLD)
                        .text_color(p.ink)
                        .child(format!("「{name}」已在设置里关闭")),
                )
                .child(
                    div()
                        .text_size(px(12.5))
                        .line_height(px(19.))
                        .text_color(p.muted)
                        .child(
                            "重新打开后这里的内容会立即恢复；也可以在「设置 → 模块开关」里启用。",
                        ),
                )
                .child(
                    div()
                        .id("mod-off-go")
                        .mt(px(4.))
                        .h(px(32.))
                        .px(px(12.))
                        .flex()
                        .items_center()
                        .rounded(p.r(8.))
                        .border_1()
                        .border_color(p.line)
                        .text_size(px(12.))
                        .text_color(p.ink)
                        .cursor_pointer()
                        .child("去设置 · 模块开关")
                        .on_click(cx.listener(|this, _, _, cx| {
                            *this.ui.set_sec_mut() = 1;
                            this.go(Page::Settings, cx);
                            cx.notify();
                        })),
                );
            return div()
                .flex()
                .justify_center()
                .pt(px(72.))
                .child(card)
                .into_any_element();
        }
        // 窄窗判定要在组装页面之前算：真壳 600 宽时首页右列会整块折到左列下方。
        {
            let rail0: f32 = if p.pack.island() {
                crate::layout::RAIL_W
            } else {
                0.
            };
            let side0 = if p.kind == crate::theme::Kind::Console {
                rail0
            } else if self.prefs.sidebar() {
                rail0.max(220.)
            } else {
                0.
            };
            let avail0 = (window.viewport_size().width.as_f32() - side0 - 52.).max(320.);
            *self.ui.narrow_mut() = avail0 < 680.;
            *self.ui.content_w_mut() = avail0;
        }
        let inner: AnyElement = match self.ui.page() {
            Page::Home => self.page_home(p, cx).into_any_element(),
            Page::Library => self.page_library(p, cx).into_any_element(),
            Page::Show => self.page_show(p, cx).into_any_element(),
            Page::LocalFiles => self.page_local_files(p, cx).into_any_element(),
            Page::Downloads => self.page_downloads(p, cx).into_any_element(),
            Page::Inbox => self.page_inbox(p, cx).into_any_element(),
            Page::Discover => self.page_discover(p, cx).into_any_element(),
            Page::Radio => self.page_radio(p, cx).into_any_element(),
            Page::Search => self.page_search(p, cx).into_any_element(),
            Page::Queue => self.page_queue(p, cx).into_any_element(),
            Page::History => self.page_history(p, cx).into_any_element(),
            Page::Stats => self.page_stats(p, cx).into_any_element(),
            Page::Favorites => self.page_favorites(p, cx).into_any_element(),
            Page::Bookmarks => self.page_bookmarks(p, cx).into_any_element(),
            Page::Video => self.page_video(p, cx).into_any_element(),
            Page::Notes => self.page_notes(p, cx).into_any_element(),
            Page::Modes => self.page_modes(p, cx).into_any_element(),
            Page::Subs => self.page_subs_console(p, cx).into_any_element(),
            Page::Excerpts => self.page_excerpts(p, cx).into_any_element(),
            Page::Bites => self.page_bites(p, cx).into_any_element(),
            Page::Settings => self.page_settings(p, cx).into_any_element(),
            Page::Episode => self.page_episode(p, cx).into_any_element(),
            Page::Reader => self.page_reader(p, window, cx).into_any_element(),
        };
        // 报纸 / 影集 / 播控台是宽版式，内容区跟着放宽；海报墙要更宽
        // 官方 console：`html[data-theme="console"] .page{padding:26px 26px 46px}` 且 max-width 被放开，
        // 正文直接铺满整幅（1440 下从 26 到 1414），不是居中的定宽栏。
        // 浮岛侧栏（液态玻璃 / 玻璃拟态 2.0）会从整幅里吃掉一条竖带，
        // 页面宽度必须扣掉它，否则窄窗下三列版式会被窗口右缘裁掉。
        let rail = if p.pack.island() {
            crate::layout::RAIL_W
        } else {
            0.
        };
        let poster = p.pack.poster();
        let page_now = self.ui.page();
        let vw0 = window.viewport_size().width.as_f32();
        let width = if poster {
            // 真壳 `.page{max-width:none}`：海报墙主题内容就是整幅视口
            vw0.max(crate::layout::MIN_COL_W)
        } else if p.kind == crate::theme::Kind::Console
            || (p.pack.island() && !self.prefs.sidebar())
        {
            // 真壳 console 的 `.page` 自带 26 内距、宽度就是整幅；外层再减 52 会变成双重内缩
            (window.viewport_size().width.as_f32() - rail).max(crate::layout::MIN_COL_W)
        } else if p.pack.island() {
            // 玻璃包 `.main{max-width:none;padding:0 26px}`：正文跟着整幅铺开，
            // 不能再套 1032 定宽稿（那样 1440 下播客库只剩 2 列）。
            (vw0 - rail).max(crate::layout::MIN_COL_W)
        } else if p.pack.poster() {
            (crate::layout::PAGE_NEWS_W - rail).max(crate::layout::MIN_COL_W)
        } else {
            (crate::layout::design_w(p.kind).unwrap_or(crate::layout::PAGE_DEFAULT_W) - rail)
                .max(crate::layout::MIN_COL_W)
        };
        // 设计稿宽度是 1120/1440 下的目标值；窗口更窄时必须让位，否则整栏会被窗口右缘裁掉。
        // 左侧栏是浮在内容上的：非播控台的版式要把它整条宽度让出来。
        let side = if poster {
            0.
        } else if p.kind == crate::theme::Kind::Console {
            rail
        } else if self.prefs.sidebar() {
            rail.max(crate::layout::SIDEBAR_W)
        } else {
            0.
        };
        // 播控台/设置页自己在页面里画 26 内距（真壳 `.page{padding:26px}`），这里不能再扣 52，
        // 否则内容宽会少一整条（1120 下 1068 → 1016，电台四列会掉成三列）。
        let own_pad = poster
            || p.pack.island()
            || p.kind == crate::theme::Kind::Console
            || self.ui.page() == Page::Settings;
        let avail = crate::layout::avail_w(window.viewport_size().width.as_f32(), side, own_pad);
        let width = width.min(avail);
        *self.ui.page_w_mut() = width;
        *self.ui.page_h_mut() = window.viewport_size().height.as_f32().max(200.);
        if crate::probe::on("MYT_GEO") {
            crate::log_debug!(
                "geo",
                "vw={:.0} side={:.0} own_pad={} avail={:.0} width={:.0}",
                window.viewport_size().width.as_f32(),
                side,
                own_pad,
                avail,
                width
            );
        }
        div()
            .w_full()
            .max_w(px(width))
            .flex()
            .flex_col()
            // 真壳玻璃包 `.main{padding:0 26px}`：除设置页自己带页内距外，统一在版心两侧留 26。
            .when(p.pack.island() && page_now != Page::Settings, |d| {
                d.px(px(crate::layout::PAGE_PAD))
            })
            .when(
                poster && page_now != Page::Home && page_now != Page::Reader,
                |d| {
                    if page_now == Page::Show {
                        d
                    } else {
                        d.pt(px(26.)).pl(px(78.)).pr(px(vw0 * 0.032))
                    }
                },
            )
            // Folia 浮动 dock（展开约 103 高、距底 20）不占文档流，页面底部必须留出安全区；
            // Home 是满幅海报墙、Show 在页面内部自己留底部空间。
            .pb(px(if poster {
                if matches!(page_now, Page::Home | Page::Show) {
                    0.
                } else {
                    crate::layout::FOLIA_DOCK_SAFE
                }
            } else if matches!(self.ui.page(), Page::Reader) {
                92.
            } else {
                56.
            }))
            .child(inner)
            .children(if matches!(self.ui.page(), Page::Home) {
                self.html_block(p)
            } else {
                None
            })
            .into_any_element()
    }

    // —— 首页 ——

    pub(super) fn disc_genre(cat: u8) -> u32 {
        match cat {
            1 => 1318,  // 科技
            2 => 1321,  // 商业
            3 => 1303,  // 喜剧
            4 => 1489,  // 新闻
            5 => 1324,  // 社会与文化
            6 => 1533,  // 科学
            7 => 1512,  // 健康
            8 => 1487,  // 历史
            9 => 1488,  // 真实犯罪
            10 => 1301, // 艺术
            _ => 0,
        }
    }

    /// console 空态：真壳 `.empty-line`（虚线框 + 34px 圆底点 + 12.5/1.8 说明，可带按钮）。
    pub(super) fn con_empty(
        p: &Palette,
        text: &str,
        action: Option<AnyElement>,
        _h: f32,
        _mt: f32,
    ) -> Div {
        // 真壳 `.empty-line`：min-height:clamp(170px,30vh,260px)，700 高视口即 210；
        // margin:14px 0；淡面板底 + 虚线边。_h/_mt 仅保留调用兼容，不再压扁空态框。
        // 海报墙统一走公共空态（与 empty_card 同一实现），不再单独维护一套圆环/边框/底色。
        if p.pack.poster() {
            return poster_empty_state(p, text, action, 0.);
        }
        let card = div()
            .flex()
            .flex_col()
            .items_center()
            .justify_center()
            .gap(px(8.))
            .h(px(210.))
            .px(px(20.))
            .py(px(26.))
            .border_1()
            .border_dashed()
            .border_color(if p.pack == crate::theme::Pack::MinimalMaxi {
                p.line
            } else {
                p.line.opacity(0.78)
            })
            .bg(if p.pack == crate::theme::Pack::MinimalMaxi {
                crate::theme::tokens::clear()
            } else {
                p.panel.opacity(0.4)
            })
            .rounded(if p.pack == crate::theme::Pack::MinimalMaxi {
                px(8.)
            } else {
                p.r(13.)
            });
        let mut card = card
            .child(
                div()
                    .flex()
                    .items_center()
                    .justify_center()
                    .size(px(34.))
                    .mb(px(2.))
                    .rounded_full()
                    .border_1()
                    .border_color(p.line)
                    .child(if p.pack == crate::theme::Pack::MinimalMaxi {
                        div()
                            .size(px(10.))
                            .rounded_full()
                            .bg(gpui::rgba(0xe10d0099))
                            .into_any_element()
                    } else {
                        div()
                            .size(px(12.))
                            .rounded_full()
                            .border_1()
                            .border_color(p.muted.opacity(0.55))
                            .into_any_element()
                    }),
            )
            .child(
                div()
                    .text_size(px(12.5))
                    .line_height(px(22.5))
                    .text_color(p.muted)
                    .text_align(gpui::TextAlign::Center)
                    .child(text.to_string()),
            );
        if let Some(a) = action {
            card = card.child(a);
        }
        card
    }
}
