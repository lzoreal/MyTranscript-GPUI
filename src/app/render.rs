use crate::app::*;
use crate::theme::{Kind, Shell};
use gpui::{Context, IntoElement, KeyDownEvent, Window, div, px};
impl Render for AppState {
    fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let wb = window.bounds();
        self.ui.win_box = (
            wb.origin.x.as_f32(),
            wb.origin.y.as_f32(),
            wb.size.width.as_f32(),
            wb.size.height.as_f32(),
        );
        if !self.rt.keys_ready {
            self.rt.keys_ready = true;
            self.ui.keys.focus(window, cx);
        }
        let p = self.palette();
        // 标题栏 / 窗口描边按当前主题染色（默认跟随系统，浅色系统会在顶上留一条白带）
        let bg8 = (
            (p.bg.r * 255.).round() as u8,
            (p.bg.g * 255.).round() as u8,
            (p.bg.b * 255.).round() as u8,
        );
        if self.rt.chrome_for != Some(bg8) {
            self.rt.chrome_for = Some(bg8);
            let ink8 = (
                (p.ink.r * 255.).round() as u8,
                (p.ink.g * 255.).round() as u8,
                (p.ink.b * 255.).round() as u8,
            );
            crate::winchrome::apply(bg8, ink8);
        }
        let top_shell = p.shell == Shell::Top;
        // 真站窄屏会把通道条压成「单行标签、无 CH 号」（实测 970 宽：按钮 40×62、padding 0 8、::before none；
        // 1440 宽：按钮 74×62、padding 0 12、::before "CH " counter）。断点取 1100。
        let vw: f32 = f32::from(window.viewport_size().width);
        let mut root = div()
            .relative()
            .flex()
            .when(top_shell, |d| d.flex_col())
            .size_full()
            // 系统拖进来的文件在 gpui 里会变成一次「内部拖拽」，载荷是 ExternalPaths
            .on_drop::<gpui::ExternalPaths>(cx.listener(
                |this, paths: &gpui::ExternalPaths, _, cx| {
                    let v: Vec<std::path::PathBuf> = paths.paths().to_vec();
                    this.import_paths(&v, cx);
                },
            ))
            .bg(p.bg)
            .text_color(p.ink)
            .font_family(p.font())
            .track_focus(&self.ui.keys)
            // 点页面空白处让文本框失焦（字段自己会 stop_propagation，所以只清别人的）
            .on_mouse_down(
                gpui::MouseButton::Left,
                cx.listener(|this, ev: &gpui::MouseDownEvent, _, cx| {
                    // 点空白收起设置页的下拉（select 自绘菜单）。注意必须判别落点：
                    // 按下时先收到 mousedown、再收到菜单项的 click；无脑清空会让选项永远点不中。
                    let inside = this.ui.sel_rect.map_or(false, |r| {
                        let (x, y) = (f32::from(ev.position.x), f32::from(ev.position.y));
                        x >= r.0 && x <= r.0 + r.2 && y >= r.1 && y <= r.1 + r.3
                    });
                    let menu = if this.ui.sel_menu.is_some() && !inside {
                        this.ui.sel_menu = None;
                        this.ui.sel_rect = None;
                        true
                    } else {
                        false
                    };
                    if this.ui.field_focus.take().is_some() {
                        this.ui.field_drag = None;
                        cx.notify();
                    } else if menu {
                        cx.notify();
                    }
                }),
            )
            // 全局快捷键：空格 播放/暂停，←/→ 后退/前进，Esc 关浮层或收起播放器。
            // 搜索框拿到焦点时让位（那边要接收空格与字符）。
            .on_key_down(cx.listener(|this, ev: &KeyDownEvent, window, cx| {
                if this.ui.page == Page::Search && this.ui.focus.is_focused(window) {
                    return;
                }
                match ev.keystroke.key.as_str() {
                    "space" => {
                        this.toggle_play();
                        cx.notify();
                    }
                    "left" => {
                        this.skip_by(-15.);
                        cx.notify();
                    }
                    "right" => {
                        this.skip_by(30.);
                        cx.notify();
                    }
                    "escape" => {
                        if this.ui.sel_menu.take().is_some() {
                            cx.notify();
                        } else if this.ui.sheet.take().is_some() {
                            cx.notify();
                        } else if this.ui.player_open {
                            this.ui.player_open = false;
                            cx.notify();
                        }
                    }
                    _ => {}
                }
            }));

        // 播控台的播放页是独立一屏：真壳 body.player-open 会把通道条 / 顶栏 / 侧栏一起让位，
        // 只留 44 顶部条 + 逐句稿 + 95 dock（几何实测见 reader_full 的注释）。
        if self.prefs.kind == Kind::Console && self.ui.page == Page::Reader {
            // 真壳 player-open 时通道条仍然在（它在 .app 之外），下面再压一条 44 的阅读器条
            root = root.child(self.console_strip(&p, vw, cx));
            root = root.child(self.reader_full(&p, window, cx));
            if self.ui.sheet.is_some() {
                root = root.child(self.sheet_overlay(&p, cx));
            }
            if let Some(toast) = self.toast_layer(&p) {
                root = root.child(toast);
            }
            return root;
        }

        if top_shell {
            root = root.child(self.console_strip(&p, vw, cx));
        } else if self.prefs.sidebar {
            let bar = self.sidebar(&p, cx);
            if p.pack.island() {
                // 浮岛侧栏：外层留 12px 边，岛自己圆角
                root = root.child(
                    div()
                        .flex()
                        .flex_col()
                        .h_full()
                        .py(px(12.))
                        .pl(px(12.))
                        .child(bar),
                );
            } else {
                root = root.child(bar);
            }
        }
        // 玻璃包的背景光晕，垫在最底下
        if p.pack.island() {
            root = root.child(self.glass_backdrop(&p));
        }
        // 主题包纹理（CRT 扫描线 / 荫罩 / 刷新带 / 机位框）盖在整棵树上，不吃事件
        if p.pack.crt() {
            root = root.child(self.crt_layer(&p));
        }

        let body = self.page_body(&p, window, cx);
        let mut main = div()
            .flex()
            .flex_col()
            .flex_1()
            .min_w_0()
            .min_h_0()
            .overflow_hidden()
            .child(self.topbar(&p, window, cx))
            .child(
                div()
                    .id("scroller")
                    .flex_1()
                    .min_h_0()
                    .overflow_y_scroll()
                    .track_scroll(&self.ui.scroll)
                    .flex()
                    .flex_col()
                    .items_stretch()
                    .child(
                        div()
                            .h(px(if self.prefs.kind == Kind::Console {
                                0.
                            } else {
                                30.
                            }))
                            .flex_none(),
                    )
                    .child(div().flex().w_full().min_w_0().flex_none().child(body))
                    // 播控台的贴底全宽 dock 会盖住最后一段内容，官方靠 --bottom 留白
                    .when(self.prefs.kind == Kind::Console, |d| d.pb(px(0.))),
            );
        if !self.ui.player_open && self.ui.page != Page::Reader {
            main = main.child(self.mini_player(&p, cx));
        }
        if self.ui.page == Page::Reader && !self.ui.player_open {
            let left = if self.prefs.sidebar { 220. } else { 0. };
            let w = window.viewport_size().width.as_f32();
            root = root.child(self.reader_bar(&p, left, w, cx));
        }
        root = root.child(main);

        if self.ui.player_open {
            root = root.child(self.player_overlay(&p, window, cx));
        }
        if self.ui.sheet.is_some() {
            root = root.child(self.sheet_overlay(&p, cx));
        }
        if let Some(toast) = self.toast_layer(&p) {
            root = root.child(toast);
        }
        root
    }
}
