//! 真文本输入框：按 gpui 官方 `EntityInputHandler` + `ElementInputHandler` 实现，
//! 走系统输入法（含中文）、系统剪贴板、退格/方向键，全部由平台送到当前聚焦字段。

use gpui::{
    App, Bounds, Context, Div, ElementInputHandler, EntityInputHandler, Font, Hsla,
    InteractiveElement, MouseButton, ParentElement, Pixels, Point, Styled, TextAlign,
    TextInputConfiguration, TextRun, UTF16Selection, Window, canvas, div, fill, point, px, size,
};

use std::cell::Cell;
use std::rc::Rc;

use crate::app::AppState;
use crate::theme::Palette;

mod geom;
mod ime;
mod text;

/// 上一帧是否已把输入框的 handler 交给平台（只给日志去抖用：挂上/摘掉各打一行）。
static PAINT_ON: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);

pub(crate) use geom::{FS, Geom, LH};

pub use text::*;

/// 所有可编辑字段。官方设置页里的文本框 / 文本域都在这里。
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Field {
    AiKey,
    AiBase,
    AiModel,
    /// 自动翻译：接口地址 / Key / 模型（Azure 与 OpenAI 兼容用）
    TrEndpoint,
    TrKey,
    TrModel,
    Proxy,
    Css,
    Html,
    Region,
    /// 外观与主题：主题名称（存成网格卡片时用）
    ThemeName,
    /// 外观与主题：手机 CSS（官方只给手机版式用）
    ThemeMobile,
    /// 「添加 RSS」浮层里的 feed 地址（真输入框，订阅时真去拉）
    FeedUrl,
    /// 发现页「在线搜索」的关键词（走 Apple 目录）
    DiscQ,
    /// 电台页搜索关键词（走 radio-browser 目录）
    RadioQ,
    /// 「添加直播流」的台名 / 流地址（真壳是我电台 tab 里的内联表单）
    StName,
    StUrl,
    /// 笔记标题 / 正文（复用同一套 IME + 选区实现）
    NoteTitle,
    NoteBody,
    /// 精听第 4 步：一句话复述（保存进本集笔记）
    IntNote,
    /// 「加入播放列表」浮层里的新列表名
    PlaylistName,
    /// AI 学英语 › 练习：填空 / 听写的作答框
    StudyAnswer,
    /// AI 学英语 › 问答的输入框（真壳 `#studyAskInput`）
    AskInput,
    /// 下载管理页的过滤框（真壳 `#downloadsFilter`）
    DlQ,
    /// 单集页「本集问答」的提问框（真壳 `.ask-input`）
    AskQ,
}

impl Field {
    pub fn key(self) -> &'static str {
        match self {
            Field::AiKey => "ai_key",
            Field::AiBase => "ai_base",
            Field::AiModel => "ai_model",
            Field::TrEndpoint => "tr_endpoint",
            Field::TrKey => "tr_key",
            Field::TrModel => "tr_model",
            Field::Proxy => "proxy",
            Field::Css => "css",
            Field::Html => "html",
            Field::Region => "region",
            Field::ThemeName => "theme_name",
            Field::ThemeMobile => "theme_mobile",
            Field::FeedUrl => "feed_url",
            Field::DiscQ => "disc_q",
            Field::RadioQ => "radio_q",
            Field::StName => "st_name",
            Field::StUrl => "st_url",
            Field::NoteTitle => "note_title",
            Field::NoteBody => "note_body",
            Field::IntNote => "intensive_note",
            Field::PlaylistName => "pl_name",
            Field::StudyAnswer => "study_answer",
            Field::AskInput => "ask_input",
            Field::DlQ => "dl_q",
            Field::AskQ => "ask_q",
        }
    }
    pub fn placeholder(self) -> &'static str {
        match self {
            Field::AiKey => "sk-…",
            Field::AiBase => "https://api.openai.com/v1",
            Field::AiModel => "gpt-4o-mini / whisper-1",
            Field::TrEndpoint => "https://api.cognitive.microsofttranslator.com",
            Field::TrKey => "翻译服务的 Key",
            Field::TrModel => "gpt-4o-mini",
            Field::Proxy => "http://127.0.0.1:7890",
            Field::Css => "--accent: #7c5cff;\n--bg: #0e0b16;",
            Field::Html => "<p>首页底部的自定义区块</p>",
            Field::Region => "{ \"regions\": [] }",
            Field::ThemeName => "我的主题（留空自动编号）",
            Field::ThemeMobile => ":root{\n  --accent:#8fb3ff;\n  --surface-1:#141821;\n}",
            Field::FeedUrl => "https://example.com/feed.xml",
            Field::DiscQ => "搜索全网播客，例如 SmartLess、design…",
            Field::RadioQ => "搜电台名，比如 BBC、爵士…",
            Field::StName => "台名，比如 我的爵士台",
            Field::StUrl => "https://example.com/stream.mp3",
            Field::NoteTitle => "给这条笔记起个标题…",
            Field::NoteBody => "记录这段播客里的观点、摘录或想法…",
            Field::IntNote => "用一句话复述这一集，保存后进本集笔记…",
            Field::PlaylistName => "新列表名，例如「通勤」「睡前」",
            Field::StudyAnswer => "填入被挖掉的词",
            Field::AskInput => "例如：这集说的三个方法是什么？",
            Field::DlQ => "搜索节目或单集…",
            Field::AskQ => "问这一集：他为什么这么说？/ 这集提过哪些车？",
        }
    }
    /// 直接当搜索框用：不套设置页那种「标题 + 副标 + 分隔线」的外壳。
    fn inline(self) -> bool {
        matches!(
            self,
            Field::DiscQ
                | Field::RadioQ
                | Field::StName
                | Field::StUrl
                | Field::StudyAnswer
                | Field::AskInput
                | Field::DlQ
                | Field::AskQ
        )
    }

    fn tall(self) -> bool {
        matches!(
            self,
            Field::Css
                | Field::Html
                | Field::Region
                | Field::ThemeMobile
                | Field::NoteBody
                | Field::IntNote
        )
    }
    /// 反查（截图/自动化用 `MYT_FIELD=ai_base` 指定聚焦字段）。
    pub fn from_key(key: &str) -> Option<Field> {
        [
            Field::AiKey,
            Field::AiBase,
            Field::AiModel,
            Field::Proxy,
            Field::Css,
            Field::Html,
            Field::Region,
            Field::ThemeName,
            Field::ThemeMobile,
            Field::FeedUrl,
            Field::DiscQ,
            Field::RadioQ,
            Field::StName,
            Field::StUrl,
            Field::NoteTitle,
            Field::NoteBody,
            Field::IntNote,
            Field::StudyAnswer,
            Field::AskInput,
            Field::DlQ,
            Field::AskQ,
        ]
        .into_iter()
        .find(|f| f.key() == key)
    }
}

pub fn utf16_len(s: &str) -> usize {
    s.chars().map(|c| c.len_utf16()).sum()
}

/// UTF-16 下标 → 字节下标（越界收敛到末尾）。
pub(crate) fn byte_at(s: &str, mut i: usize) -> usize {
    let mut acc = 0;
    for (b, c) in s.char_indices() {
        if acc >= i {
            return b;
        }
        acc += c.len_utf16();
        if acc > i {
            // 落在代理对中间：退回该字符起点
            return b;
        }
    }
    let _ = &mut i;
    s.len()
}

impl AppState {
    pub fn field_value(&self, f: Field) -> &String {
        match f {
            Field::AiKey => &self.prefs.ai_key,
            Field::AiBase => &self.prefs.ai_base,
            Field::AiModel => &self.prefs.ai_model,
            Field::TrEndpoint => &self.prefs.tr_endpoint,
            Field::TrKey => &self.prefs.tr_key,
            Field::TrModel => &self.prefs.tr_model,
            Field::Proxy => &self.prefs.proxy,
            Field::Css => &self.prefs.css_override,
            Field::Html => &self.prefs.html_override,
            Field::Region => &self.prefs.region_json,
            Field::ThemeName => &self.prefs.theme_name,
            Field::ThemeMobile => &self.prefs.theme_mobile,
            Field::FeedUrl => &self.ui.feed_url,
            Field::DiscQ => &self.ui.disc_q,
            Field::RadioQ => &self.library.radio_q,
            Field::StName => &self.ui.st_name,
            Field::StUrl => &self.ui.st_url,
            Field::NoteTitle => &self.ui.note_title,
            Field::NoteBody => &self.ui.note_body,
            Field::IntNote => &self.library.intensive_note,
            Field::PlaylistName => &self.ui.pl_name,
            Field::StudyAnswer => &self.ui.practice.input,
            Field::AskInput => &self.ui.study_ai.ask.input,
            Field::DlQ => &self.ui.dl_q,
            Field::AskQ => &self.ui.ask_input,
        }
    }

    pub fn field_mut(&mut self, f: Field) -> &mut String {
        match f {
            Field::AiKey => &mut self.prefs.ai_key,
            Field::AiBase => &mut self.prefs.ai_base,
            Field::AiModel => &mut self.prefs.ai_model,
            Field::TrEndpoint => &mut self.prefs.tr_endpoint,
            Field::TrKey => &mut self.prefs.tr_key,
            Field::TrModel => &mut self.prefs.tr_model,
            Field::Proxy => &mut self.prefs.proxy,
            Field::Css => &mut self.prefs.css_override,
            Field::Html => &mut self.prefs.html_override,
            Field::Region => &mut self.prefs.region_json,
            Field::ThemeName => &mut self.prefs.theme_name,
            Field::ThemeMobile => &mut self.prefs.theme_mobile,
            Field::FeedUrl => &mut self.ui.feed_url,
            Field::DiscQ => &mut self.ui.disc_q,
            Field::RadioQ => &mut self.library.radio_q,
            Field::StName => &mut self.ui.st_name,
            Field::StUrl => &mut self.ui.st_url,
            Field::NoteTitle => &mut self.ui.note_title,
            Field::NoteBody => &mut self.ui.note_body,
            Field::IntNote => &mut self.library.intensive_note,
            Field::PlaylistName => &mut self.ui.pl_name,
            Field::StudyAnswer => &mut self.ui.practice.input,
            Field::AskInput => &mut self.ui.study_ai.ask.input,
            Field::DlQ => &mut self.ui.dl_q,
            Field::AskQ => &mut self.ui.ask_input,
        }
    }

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
        self.input_row_full(p, f, Some(title), Some(sub), None, None, Some(width), cx)
    }

    /// 撑满剩余宽度的输入框：真壳里「本集问答」的 `.ask-input` 是 `flex:1`，
    /// 按钮紧随其后，所以宽度由外层容器决定（`wrap` 只用于长文本换行估算）。
    pub fn input_row_grow(&mut self, p: &Palette, f: Field, cx: &mut Context<Self>) -> Div {
        self.input_row_full(p, f, None, None, None, None, None, cx)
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
        cx: &mut Context<Self>,
    ) -> Div {
        let focused = self.ui.field_focus == Some(f);
        let value = self.field_value(f).clone();
        let _sel = self.ui.field_sel;
        let empty = value.is_empty();
        let shown = if empty {
            ph.unwrap_or_else(|| f.placeholder().to_string())
        } else {
            value.clone()
        };
        let text_color = if empty { p.dim } else { p.ink };
        let handle = self.ui.field_handle.clone();
        let entity = cx.entity();

        let h = if let Some(h) = h_override {
            h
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
        let pad_x = 9.;
        let pad_y = if f.tall() { 8. } else { 7. };
        let wrap = (width.unwrap_or(1154.) - pad_x * 2.).max(24.);
        let family: &'static str = if f.tall() { "Consolas" } else { p.font() };
        let ink: Hsla = text_color.into();
        let accent: Hsla = p.accent.into();
        // 字段矩形由 canvas 的 prepaint/paint 记下来，点击时用它换算到文本坐标
        let geom: Rc<Cell<Option<Bounds<Pixels>>>> = Rc::new(Cell::new(None));

        // 点击 / 拖动的落点换算：像素 → 原串字节 → UTF-16
        let hit: Rc<dyn Fn(&Window, Point<Pixels>, Bounds<Pixels>) -> usize> = {
            let value = value.clone();
            let scroll = if f.tall() { self.ui.field_scroll } else { 0. };
            Rc::new(
                move |window: &Window, at: Point<Pixels>, bounds: Bounds<Pixels>| -> usize {
                    let g = Geom::build(window, &value, family, ink, wrap);
                    let local = Point {
                        x: at.x - bounds.left() - px(pad_x),
                        y: at.y - bounds.top() - px(pad_y) + px(scroll),
                    };
                    let byte = g.index_at(local);
                    value[..byte.min(value.len())]
                        .chars()
                        .map(|c| c.len_utf16())
                        .sum()
                },
            )
        };
        let geom_down = geom.clone();
        let hit_down = hit.clone();
        let geom_move = geom.clone();
        let hit_move = hit.clone();

        let mut area = div()
            .relative()
            .h(px(h))
            .rounded(p.r(8.))
            .border_1()
            .border_color(if focused { p.accent } else { p.line })
            .bg(if focused { p.panel } else { p.panel2 })
            .overflow_hidden()
            .id(f.key())
            // 必须 track_focus：gpui 只让「焦点路径里」的元素持有焦点，不注册则
            // `window.focus(&handle)` 会被丢弃（is_focused 一直 false，字符/IME 全进不来）。
            .track_focus(&handle)
            .child(
                div()
                    .absolute()
                    .left(px(pad_x))
                    .top(px(pad_y - if f.tall() { self.ui.field_scroll } else { 0. }))
                    .right(px(pad_x))
                    .text_size(px(FS))
                    .line_height(px(LH))
                    .font_family(family)
                    .text_color(text_color)
                    .child(shown),
            )
            .child({
                let geom_paint = geom.clone();
                let value = value.clone();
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
                            if this.ui.field_focus == Some(f) {
                                this.ui.field_rect = Some(rect);
                                this.ui.field_family = family;
                            }
                        });
                        let (scroll, boxed) = {
                            let e = entity.read(cx);
                            (
                                e.ui.field_scroll,
                                (bounds.size.width.as_f32(), bounds.size.height.as_f32()),
                            )
                        };
                        entity.update(cx, |this, _| this.ui.field_box = Some(boxed));
                        // 首帧（或外部改了选区/文本）时把滚动补算一次；变了就再画一帧
                        if f.tall() && entity.read(cx).ui.field_focus == Some(f) {
                            entity.update(cx, |this, cx2| {
                                let before = this.ui.field_scroll;
                                this.sync_field_scroll(window);
                                if (this.ui.field_scroll - before).abs() > 0.5 {
                                    cx2.notify();
                                }
                            });
                        }
                        let scroll = if f.tall() { scroll } else { 0. };
                        let on = entity.read(cx).ui.field_focus == Some(f);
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
                        let field_sel = entity.read(cx).ui.field_sel;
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
                        let origin =
                            point(bounds.left() + px(pad_x), bounds.top() + px(pad_y - scroll));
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
                    this.ui.field_focus = Some(f);
                    this.ui.field_anchor = i;
                    this.ui.field_sel = (i, i);
                    this.ui.field_drag = Some(f);
                    let handle = this.ui.field_handle.clone();
                    window.focus(&handle, cx);
                    this.sync_field_scroll(window);
                    // 别让根节点的「点空白失焦」把它清掉
                    cx.stop_propagation();
                    cx.notify();
                }),
            )
            .on_mouse_move(
                cx.listener(move |this, ev: &gpui::MouseMoveEvent, window, cx| {
                    if this.ui.field_drag != Some(f) || this.ui.field_focus != Some(f) {
                        return;
                    }
                    let Some(b) = geom_move.get() else { return };
                    let i = hit_move(window, ev.position, b);
                    let a = this.ui.field_anchor;
                    this.ui.field_sel = (a.min(i), a.max(i));
                    cx.notify();
                }),
            )
            .on_mouse_up(
                MouseButton::Left,
                cx.listener(|this, _, _, cx| {
                    if this.ui.field_drag.take().is_some() {
                        cx.notify();
                    }
                }),
            );
        // 固定宽（表单/搜索框）或撑满（真壳里 flex:1 的行内输入）
        area = match width {
            Some(w) => area.w(px(w)),
            None => area.flex_1().min_w(px(0.)),
        };

        if f.inline() {
            // 搜索框形态：只要那颗 30 高的框（撑满款再包一层 flex，好让 flex:1 生效）
            return if width.is_none() {
                div().flex().flex_1().min_w(px(0.)).child(area)
            } else {
                div().child(area)
            };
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
                            .text_size(px(12.5))
                            .font_weight(gpui::FontWeight::BOLD)
                            .text_color(p.ink)
                            .child(title.unwrap_or_default().to_string()),
                    )
                    .child(
                        div()
                            .text_size(px(11.))
                            .text_color(p.dim)
                            .child(sub.unwrap_or_default().to_string()),
                    ),
            )
            .child(area)
    }

    /// 长内容跟光标：用最近一次绘制的框宽重排，把光标行夹进可视区。
    /// 只对多行字段生效；单行永远滚 0。
    pub fn sync_field_scroll(&mut self, window: &Window) {
        let (Some(f), Some((w, h))) = (self.ui.field_focus, self.ui.field_box) else {
            return;
        };
        if !f.tall() {
            self.ui.field_scroll = 0.;
            return;
        }
        let value = self.field_value(f).clone();
        let wrap = (w - 18.).max(24.);
        let g = Geom::build(window, &value, "Consolas", gpui::black().into(), wrap);
        let caret = g.pos_of(byte_at(&value, self.ui.field_sel.1)).y.as_f32();
        let vis = (h - 16.).max(LH);
        let max = (g.height - vis).max(0.);
        let mut sc = self.ui.field_scroll.clamp(0., max);
        if caret + LH - sc > vis {
            sc = caret + LH - vis;
        }
        if caret - sc < 0. {
            sc = caret;
        }
        self.ui.field_scroll = sc.clamp(0., max);
    }

    /// 阅读面板里的滑杆已经用过；这里给文本域提供右上角的小计数。
    pub fn field_counter(&self, f: Field) -> usize {
        self.field_value(f).chars().count()
    }
}
