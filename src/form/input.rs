//! 输入框渲染：单行 / 多行 / 撑满三态。
//!
//! 只负责「长什么样 + 命中怎么落点」，文本状态在 `form` 上层、几何换算在 `form::geom`。

use super::*;
use gpui::prelude::FluentBuilder;

impl AppState {
    /// 单行 / 多行输入框。外观对齐官方 `.input`：
    /// 1px 线、8 圆角、30 高（多行 96 高）、左右 9 内边距、12px 文本。
    /// 交互也按官方原生 input/textarea：点哪落哪、按住拖选、点别处失焦。
    pub fn input_row(
        &mut self,
        p: &Palette,
        f: Field,
        title: &'static str,
        sub: &'static str,
        width: f32,
        cx: &mut Context<Self>,
    ) -> Div {
        self.input_row_full(
            p,
            f,
            Some(title),
            Some(sub),
            None,
            None,
            Some(width),
            false,
            false,
            false,
            false,
            cx,
        )
    }

    /// 撑满宽度 + 指定高度（「本集问答」输入框要跟 `.btn` 同为 36 高）。
    pub fn input_row_grow_h(
        &mut self,
        p: &Palette,
        f: Field,
        h: f32,
        cx: &mut Context<Self>,
    ) -> Div {
        self.input_row_full(
            p,
            f,
            None,
            None,
            None,
            Some(h),
            None,
            false,
            false,
            false,
            false,
            cx,
        )
    }

    /// 只返回输入框本体（用于「输入框 + 按钮」同排的控件）。
    #[allow(clippy::too_many_arguments)]
    pub fn input_box_only(
        &mut self,
        p: &Palette,
        f: Field,
        ph: &str,
        width: f32,
        cx: &mut Context<Self>,
    ) -> Div {
        self.input_row_full(
            p,
            f,
            None,
            None,
            Some(ph.to_string()),
            Some(32.),
            Some(width),
            false,
            false,
            false,
            true,
            cx,
        )
    }

    /// 设置页 `.setting-row` 里的横向输入行：左 strong + 说明，右侧固定宽输入框。
    #[allow(clippy::too_many_arguments)]
    pub fn input_setting_row(
        &mut self,
        p: &Palette,
        f: Field,
        title: &'static str,
        sub: &'static str,
        ph: &str,
        width: f32,
        cx: &mut Context<Self>,
    ) -> Div {
        self.input_row_full(
            p,
            f,
            Some(title),
            Some(sub),
            Some(ph.to_string()),
            Some(32.),
            Some(width),
            false,
            false,
            true,
            false,
            cx,
        )
    }

    /// 无外壳的输入框，自带 placeholder 与高度：浮层里的内联作答框用
    /// （真壳 `.study-input`：`padding:9px 10px` → 高约 38）。
    pub fn input_row_as(
        &mut self,
        p: &Palette,
        f: Field,
        ph: &str,
        width: f32,
        height: f32,
        cx: &mut Context<Self>,
    ) -> Div {
        self.input_row_full(
            p,
            f,
            None,
            None,
            Some(ph.to_string()),
            Some(height),
            Some(width),
            false,
            false,
            false,
            false,
            cx,
        )
    }

    /// 无边框/无底色的撑满输入框：外层容器负责边框与前置图标（真壳 `#libraryFilter`）。
    pub fn input_row_bare_grow(
        &mut self,
        p: &Palette,
        f: Field,
        height: f32,
        cx: &mut Context<Self>,
    ) -> Div {
        self.input_row_full(
            p,
            f,
            None,
            None,
            None,
            Some(height),
            None,
            true,
            false,
            false,
            false,
            cx,
        )
    }

    /// 表单字段（真壳 `.note-form`）：小号 muted 标签 + 38 高输入框 / 96 高文本框，
    /// 无分隔线、无大段上下留白。
    pub fn input_row_note(
        &mut self,
        p: &Palette,
        f: Field,
        title: &'static str,
        width: f32,
        cx: &mut Context<Self>,
    ) -> Div {
        self.input_row_full(
            p,
            f,
            Some(title),
            None,
            None,
            None,
            Some(width),
            false,
            true,
            false,
            false,
            cx,
        )
    }

    #[allow(clippy::too_many_arguments)]
    fn input_row_full(
        &mut self,
        p: &Palette,
        f: Field,
        title: Option<&'static str>,
        sub: Option<&'static str>,
        ph: Option<String>,
        h_override: Option<f32>,
        width: Option<f32>,
        bare: bool,
        note: bool,
        setting: bool,
        box_only: bool,
        cx: &mut Context<Self>,
    ) -> Div {
        let focused = self.ui.field_focus() == Some(f);
        let value = self.field_value(f).clone();
        let _sel = self.ui.field_sel();
        let empty = value.is_empty();
        // 密码字段：只把等长掩码交给排版/绘制/命中测试，明文永远不进界面。
        let secret = f.secret();
        let disp: String = if secret && !empty {
            mask_secret(&value)
        } else {
            value.clone()
        };
        let shown = if empty {
            ph.unwrap_or_else(|| f.placeholder().to_string())
        } else {
            disp.clone()
        };
        let text_color = if empty { p.dim } else { p.ink };
        let handle = self.ui.field_handle().clone();
        let entity = cx.entity();

        let h = if let Some(h) = h_override {
            h
        } else if note {
            if f.tall() { 96. } else { 38. }
        } else if matches!(
            f,
            Field::Css | Field::ThemeMobile | Field::Html | Field::Region
        ) {
            150.
        } else if f.tall() {
            96.
        } else {
            30.
        };
        let pad_x = if bare {
            0.
        } else if note {
            11.
        } else {
            9.
        };
        let pad_y = if bare {
            ((h - LH) / 2.).max(0.)
        } else if note {
            9.
        } else if f.tall() {
            8.
        } else if h_override.is_some() {
            ((h - LH) / 2.).max(0.)
        } else {
            7.
        };
        let wrap = if f.tall() {
            (width.unwrap_or(1154.) - pad_x * 2.).max(24.)
        } else {
            // 单行输入框永不折行：排版宽度给足，超出框宽的内容交给横向滚动/裁切。
            100_000.
        };
        // 单行框的 field_scroll 是横向偏移（多行框仍是纵向偏移）。
        let line_scroll = if f.tall() { 0. } else { self.ui.field_scroll() };
        let family: &'static str = if f.tall() && !note {
            "Consolas"
        } else {
            p.font()
        };
        let ink: Hsla = text_color.into();
        let accent: Hsla = p.accent.into();
        // 字段矩形由 canvas 的 prepaint/paint 记下来，点击时用它换算到文本坐标
        let geom: Rc<Cell<Option<Bounds<Pixels>>>> = Rc::new(Cell::new(None));

        // 点击 / 拖动的落点换算：像素 → 原串字节 → UTF-16
        // 命中测试：窗口坐标 → 原串字节 → UTF-16 下标；签名太长，起别名
        type HitFn = dyn Fn(&Window, Point<Pixels>, Bounds<Pixels>) -> usize;
        let hit: Rc<HitFn> = {
            let value = value.clone();
            let disp = disp.clone();
            let vscroll = if f.tall() { self.ui.field_scroll() } else { 0. };
            Rc::new(
                move |window: &Window, at: Point<Pixels>, bounds: Bounds<Pixels>| -> usize {
                    let g = Geom::build(window, &disp, family, ink, wrap);
                    let local = Point {
                        x: at.x - bounds.left() - px(pad_x) + px(line_scroll),
                        y: at.y - bounds.top() - px(pad_y) + px(vscroll),
                    };
                    let byte = g.index_at(local);
                    if secret {
                        // 掩码与明文字符数相同：按字符数映射回原串的 UTF-16 选区坐标
                        let chars = disp[..byte.min(disp.len())].chars().count();
                        value.chars().take(chars).map(|c| c.len_utf16()).sum()
                    } else {
                        value[..byte.min(value.len())]
                            .chars()
                            .map(|c| c.len_utf16())
                            .sum()
                    }
                },
            )
        };
        let geom_down = geom.clone();
        let hit_down = hit.clone();
        let geom_move = geom.clone();
        let hit_move = hit.clone();

        let mut area = div().relative().h(px(h));
        if !bare && p.skeleton.is_some() {
            // 自定义主题：输入框外观走 `input` Recipe，缺省回落风格令牌。
            area = area
                .rounded(p.recipe_radius("input", p.radius.unwrap_or(8.)))
                .border(p.recipe_border_width("input", 1.))
                .border_color(if focused {
                    p.accent
                } else {
                    p.recipe_border("input").unwrap_or(p.line)
                })
                .bg(p
                    .recipe_surface("input")
                    .unwrap_or(if focused { p.panel } else { p.panel2 }));
        } else if !bare {
            let poster = p.pack.poster();
            let island = p.pack.island();
            area = area
                .rounded(if poster {
                    p.r(8.)
                } else if island && note {
                    px(12.)
                } else {
                    p.r(if note { 9. } else { 8. })
                })
                .border_1()
                .border_color(if focused { p.accent } else { p.line })
                .bg(if poster || (island && note) {
                    p.panel
                } else if note {
                    p.bg
                } else if focused {
                    p.panel
                } else {
                    p.panel2
                });
        }
        let mut area = area
            .overflow_hidden()
            .id(f.key())
            // 必须 track_focus：gpui 只让「焦点路径里」的元素持有焦点，不注册则
            // `window.focus(&handle)` 会被丢弃（is_focused 一直 false，字符/IME 全进不来）。
            .track_focus(&handle)
            .child(
                div()
                    .absolute()
                    .left(px(pad_x - line_scroll))
                    .top(px(
                        pad_y - if f.tall() { self.ui.field_scroll() } else { 0. }
                    ))
                    .right(px(pad_x))
                    .text_size(crate::ui::fs(FS))
                    .line_height(crate::ui::fs(LH))
                    .font_family(family)
                    .text_color(text_color)
                    .when(!f.tall(), |d| d.whitespace_nowrap())
                    .child(shown),
            )
            .child({
                let geom_paint = geom.clone();
                let value = disp.clone();
                let handle = handle.clone();
                let entity = entity.clone();
                canvas(
                    |_, _, _| {},
                    move |bounds: Bounds<Pixels>, _, window: &mut Window, cx: &mut App| {
                        geom_paint.set(Some(bounds));
                        let rect = (
                            bounds.left().as_f32(),
                            bounds.top().as_f32(),
                            bounds.size.width.as_f32(),
                            bounds.size.height.as_f32(),
                        );
                        entity.update(cx, |this, _| {
                            if this.ui.field_focus() == Some(f) {
                                *this.ui.field_rect_mut() = Some(rect);
                                *this.ui.field_family_mut() = family;
                            }
                        });
                        let (scroll, boxed, sel_now) = {
                            let e = entity.read(cx);
                            (
                                e.ui.field_scroll(),
                                (bounds.size.width.as_f32(), bounds.size.height.as_f32()),
                                e.ui.field_sel(),
                            )
                        };
                        entity.update(cx, |this, _| *this.ui.field_box_mut() = Some(boxed));
                        let focused_now = entity.read(cx).ui.field_focus() == Some(f);
                        // 首帧（或外部改了选区/文本）时把滚动补算一次；变了就再画一帧
                        if f.tall() && focused_now {
                            entity.update(cx, |this, cx2| {
                                let before = this.ui.field_scroll();
                                this.sync_field_scroll(window);
                                if (this.ui.field_scroll() - before).abs() > 0.5 {
                                    cx2.notify();
                                }
                            });
                        }
                        let scroll = if f.tall() {
                            entity.read(cx).ui.field_scroll()
                        } else if value.is_empty() || !focused_now {
                            // 单行框失焦/空值时回到行首
                            if scroll.abs() > 0.5 {
                                entity.update(cx, |this, cx2| {
                                    *this.ui.field_scroll_mut() = 0.;
                                    cx2.notify();
                                });
                            }
                            0.
                        } else {
                            // 单行框横向滚动：让光标始终留在可视区内，长 URL / Key 不再折行被裁掉
                            let g_line = Geom::build(window, &value, family, ink, wrap);
                            let caret_x = g_line.pos_of(byte_at(&value, sel_now.1)).x.as_f32();
                            let vis = (bounds.size.width.as_f32() - pad_x * 2.).max(24.);
                            let content_w = g_line.pos_of(value.len()).x.as_f32();
                            let max_sc = (content_w - vis + 2.).max(0.);
                            let mut sx = scroll.clamp(0., max_sc);
                            if caret_x - sx > vis - 2. {
                                sx = caret_x - (vis - 2.);
                            }
                            if caret_x - sx < 0. {
                                sx = caret_x;
                            }
                            let sx = sx.clamp(0., max_sc);
                            if (sx - scroll).abs() > 0.5 {
                                entity.update(cx, |this, cx2| {
                                    *this.ui.field_scroll_mut() = sx;
                                    cx2.notify();
                                });
                            }
                            sx
                        };
                        let on = entity.read(cx).ui.field_focus() == Some(f);
                        if on {
                            // 焦点必须落在本元素上，否则 `handle_input` 不注册、字符/IME 全丢。
                            // 窗口失活/别的窗口抢焦点都会把它清掉，所以每帧绘制时对齐一次
                            // （只在真的不等时才 focus，不会反复抖动）。
                            if !handle.is_focused(window) {
                                window.focus(&handle, cx);
                                crate::log_debug!(
                                    "form",
                                    "paint refocus field={:?} focused={}",
                                    f.key(),
                                    handle.is_focused(window)
                                );
                            }
                            // 记录「本帧是否真的把 input handler 交给平台」：字符/IME 只有挂上
                            // handler 才会进来，调不到 `replace_text_in_range` 时先看这一行。
                            if !PAINT_ON.load(std::sync::atomic::Ordering::Relaxed) {
                                PAINT_ON.store(true, std::sync::atomic::Ordering::Relaxed);
                                crate::log_debug!(
                                    "form",
                                    "paint on field={:?} focused={}",
                                    f.key(),
                                    handle.is_focused(window)
                                );
                            }
                            window.handle_input(
                                &handle,
                                ElementInputHandler::new(bounds, entity.clone()),
                                cx,
                            );
                        } else if PAINT_ON.swap(false, std::sync::atomic::Ordering::Relaxed) {
                            crate::log_debug!("form", "paint off field={:?}", f.key());
                        }
                        let field_sel = entity.read(cx).ui.field_sel();
                        if value.is_empty() {
                            if on {
                                let x = bounds.left() + px(pad_x);
                                let y = bounds.top() + px(pad_y);
                                let caret = Bounds {
                                    origin: point(x, y),
                                    size: size(px(1.5), px(LH - 1.)),
                                };
                                window.paint_quad(fill(caret, accent));
                            }
                            return;
                        }
                        let g = Geom::build(window, &value, family, ink, wrap);
                        let xscroll = if f.tall() { 0. } else { scroll };
                        let origin = point(
                            bounds.left() + px(pad_x - xscroll),
                            bounds.top() + px(pad_y - if f.tall() { scroll } else { 0. }),
                        );
                        // 选区：按视觉行分段画，跨行也对
                        if field_sel.0 != field_sel.1 {
                            let a = byte_at(&value, field_sel.0.min(field_sel.1));
                            let b = byte_at(&value, field_sel.0.max(field_sel.1));
                            let rs = g.rects(a, b);
                            for (x, top, w, hh) in rs {
                                let r = Bounds {
                                    origin: point(origin.x + px(x), origin.y + px(top)),
                                    size: size(px(w), px(hh)),
                                };
                                window.paint_quad(fill(r, accent.opacity(0.26)));
                            }
                        } else if on {
                            let caret_at = byte_at(&value, field_sel.1);
                            let pos = g.pos_of(caret_at);
                            let caret = Bounds {
                                origin: point(origin.x + pos.x, origin.y + pos.y),
                                size: size(px(1.5), px(LH - 1.)),
                            };
                            window.paint_quad(fill(caret, accent));
                        }
                    },
                )
                .absolute()
                .size_full()
            })
            .on_mouse_down(
                MouseButton::Left,
                cx.listener(move |this, ev: &gpui::MouseDownEvent, window, cx| {
                    let i = match geom_down.get() {
                        Some(b) => hit_down(window, ev.position, b),
                        None => 0,
                    };
                    *this.ui.field_focus_mut() = Some(f);
                    *this.ui.field_anchor_mut() = i;
                    *this.ui.field_sel_mut() = (i, i);
                    *this.ui.field_drag_mut() = Some(f);
                    let handle = this.ui.field_handle().clone();
                    window.focus(&handle, cx);
                    this.sync_field_scroll(window);
                    // 别让根节点的「点空白失焦」把它清掉
                    cx.stop_propagation();
                    cx.notify();
                }),
            )
            .on_mouse_move(
                cx.listener(move |this, ev: &gpui::MouseMoveEvent, window, cx| {
                    if this.ui.field_drag() != Some(f) || this.ui.field_focus() != Some(f) {
                        return;
                    }
                    let Some(b) = geom_move.get() else { return };
                    let i = hit_move(window, ev.position, b);
                    let a = this.ui.field_anchor();
                    *this.ui.field_sel_mut() = (a.min(i), a.max(i));
                    cx.notify();
                }),
            )
            .on_mouse_up(
                MouseButton::Left,
                cx.listener(|this, _, _, cx| {
                    if this.ui.field_drag_mut().take().is_some() {
                        cx.notify();
                    }
                }),
            );
        // 固定宽（表单/搜索框）或撑满（真壳里 flex:1 的行内输入）
        area = match width {
            Some(w) => area.w(px(w)),
            None => area.flex_1().min_w(px(0.)),
        };
        if box_only {
            return div().w(px(width.unwrap_or(100.))).flex_none().child(area);
        }

        if f.inline() {
            // 搜索框形态：只要那颗 30 高的框（撑满款再包一层 flex，好让 flex:1 生效）
            return if width.is_none() {
                div().flex().flex_1().min_w(px(0.)).child(area)
            } else {
                div().child(area)
            };
        }
        if note {
            return div()
                .flex()
                .flex_col()
                .gap(px(5.))
                .child(
                    div()
                        .text_size(crate::ui::fs(11.))
                        .text_color(p.muted)
                        .child(title.unwrap_or_default().to_string()),
                )
                .child(area);
        }
        if setting {
            return div()
                .flex()
                .items_center()
                .justify_between()
                .gap(px(16.))
                .py(px(12.))
                .border_b_1()
                .border_color(p.line)
                .w_full()
                .child(
                    div()
                        .flex_1()
                        .min_w(px(0.))
                        .flex()
                        .flex_col()
                        .child(
                            div()
                                .text_size(crate::ui::fs(13.))
                                .font_weight(gpui::FontWeight::SEMIBOLD)
                                .line_height(crate::ui::fs(17.))
                                .text_color(p.ink)
                                .child(title.unwrap_or_default().to_string()),
                        )
                        .when(sub.is_some_and(|s| !s.is_empty()), |d| {
                            d.child(
                                div()
                                    .mt(px(4.))
                                    .text_size(crate::ui::fs(11.))
                                    .text_color(p.muted)
                                    .line_height(crate::ui::fs(15.))
                                    .child(sub.unwrap_or_default().to_string()),
                            )
                        }),
                )
                .child(area);
        }
        div()
            .flex()
            .flex_col()
            .gap(px(7.))
            .py(px(14.))
            .border_b_1()
            .border_color(p.line)
            .child(
                div()
                    .flex()
                    .items_baseline()
                    .gap(px(8.))
                    .child(
                        div()
                            .text_size(crate::ui::fs(12.5))
                            .font_weight(gpui::FontWeight::BOLD)
                            .text_color(p.ink)
                            .child(title.unwrap_or_default().to_string()),
                    )
                    .when(sub.is_some_and(|s| !s.is_empty()), |d| {
                        d.child(
                            div()
                                .text_size(crate::ui::fs(11.))
                                .text_color(p.dim)
                                .child(sub.unwrap_or_default().to_string()),
                        )
                    }),
            )
            .child(area)
    }
}
