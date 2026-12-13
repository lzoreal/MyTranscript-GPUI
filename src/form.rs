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
        }
    }
    /// 直接当搜索框用：不套设置页那种「标题 + 副标 + 分隔线」的外壳。
    fn inline(self) -> bool {
        matches!(
            self,
            Field::DiscQ | Field::RadioQ | Field::StName | Field::StUrl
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

/// 一个字段的排版结果：每个视觉行（含自动换行）+ 它在原串里的起始字节与顶部偏移。
/// 点击定位、拖选高亮、光标都靠它，和 gpui 真正画文本用的是同一套
/// `shape_text` + `closest_index_for_position`，所以换行后的坐标也对得上。
pub(crate) struct Geom {
    lines: Vec<(usize, gpui::WrappedLine)>,
    tops: Vec<f32>,
    pub height: f32,
}

const FS: f32 = 12.;
const LH: f32 = 16.;

impl Geom {
    fn build(window: &Window, text: &str, family: &str, color: Hsla, wrap: f32) -> Geom {
        let font = Font {
            family: family.to_string().into(),
            ..Default::default()
        };
        let runs = [TextRun {
            len: text.len(),
            font,
            color,
            background_color: None,
            underline: None,
            strikethrough: None,
        }];
        let mut lines = Vec::new();
        let mut tops = Vec::new();
        let mut y = 0.;
        let mut from = 0usize;
        if !text.is_empty() {
            let shaped = window.text_system().shape_text(
                text.to_string().into(),
                px(FS),
                &runs,
                Some(px(wrap.max(24.))),
                None,
            );
            if let Ok(v) = shaped {
                for line in v {
                    let t = line.text.to_string();
                    let start = if t.is_empty() {
                        from
                    } else {
                        text[from.min(text.len())..]
                            .find(t.as_str())
                            .map(|p| from + p)
                            .unwrap_or(from)
                    };
                    let h = line.size(px(LH)).height.as_f32().max(LH);
                    lines.push((start, line));
                    tops.push(y);
                    y += h;
                    from = (start + t.len()).min(text.len());
                }
            }
        }
        Geom {
            lines,
            tops,
            height: y,
        }
    }

    /// 像素点（相对文本左上角）→ 原串字节下标。
    fn index_at(&self, at: Point<Pixels>) -> usize {
        if self.lines.is_empty() {
            return 0;
        }
        let y = at.y.as_f32();
        let mut ix = self.lines.len() - 1;
        for (k, top) in self.tops.iter().enumerate() {
            let h = self.lines[k].1.size(px(LH)).height.as_f32().max(LH);
            if y < top + h {
                ix = k;
                break;
            }
        }
        let (start, line) = &self.lines[ix];
        let local = Point {
            x: at.x,
            y: px((y - self.tops[ix]).max(0.)),
        };
        let inner = match line.closest_index_for_position(local, px(LH)) {
            Ok(v) => v,
            Err(v) => v,
        };
        (start + inner).min(start + line.len())
    }

    /// 原串字节下标 → 像素点（相对文本左上角）。
    fn pos_of(&self, byte: usize) -> Point<Pixels> {
        for (k, (start, line)) in self.lines.iter().enumerate() {
            let end = start + line.len();
            let last = k + 1 == self.lines.len();
            if (byte >= *start && byte < end) || (last && byte <= end) {
                let p = line.position_for_index((byte - start).min(line.len()), px(LH));
                let x = p.map(|p| p.x.as_f32()).unwrap_or(0.);
                return point(px(x), px(self.tops[k]));
            }
        }
        point(px(0.), px(0.))
    }

    /// 选区按视觉行切片，返回每行要画的矩形（相对文本左上角）。
    fn rects(&self, a: usize, b: usize) -> Vec<(f32, f32, f32, f32)> {
        let mut out = Vec::new();
        for (k, (start, line)) in self.lines.iter().enumerate() {
            let lstart = *start;
            let lend = start + line.len();
            let lo = a.max(lstart);
            let hi = b.min(lend);
            if lo >= hi {
                continue;
            }
            let x0 = line
                .position_for_index(lo - lstart, px(LH))
                .map(|p| p.x.as_f32())
                .unwrap_or(0.);
            let x1 = line
                .position_for_index(hi - lstart, px(LH))
                .map(|p| p.x.as_f32())
                .unwrap_or(0.);
            if x1 > x0 {
                out.push((x0, self.tops[k], x1 - x0, LH));
            }
        }
        out
    }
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
        let focused = self.ui.field_focus == Some(f);
        let value = self.field_value(f).clone();
        let _sel = self.ui.field_sel;
        let empty = value.is_empty();
        let shown = if empty {
            f.placeholder().to_string()
        } else {
            value.clone()
        };
        let text_color = if empty { p.dim } else { p.ink };
        let handle = self.ui.field_handle.clone();
        let entity = cx.entity();

        let h = if matches!(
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
        let wrap = (width - pad_x * 2.).max(24.);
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

        let area = div()
            .relative()
            .w(px(width))
            .h(px(h))
            .rounded(p.r(8.))
            .border_1()
            .border_color(if focused { p.accent } else { p.line })
            .bg(if focused { p.panel } else { p.panel2 })
            .overflow_hidden()
            .id(f.key())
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
                            window.handle_input(
                                &handle,
                                ElementInputHandler::new(bounds, entity.clone()),
                                cx,
                            );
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

        if f.inline() {
            // 搜索框形态：只要那颗 30 高的框
            return div().child(area);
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
                            .child(title),
                    )
                    .child(div().text_size(px(11.)).text_color(p.dim).child(sub)),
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

impl EntityInputHandler for AppState {
    fn text_for_range(
        &mut self,
        range_utf16: std::ops::Range<usize>,
        _adjusted_range: &mut Option<std::ops::Range<usize>>,
        _window: &mut Window,
        _cx: &mut Context<Self>,
    ) -> Option<String> {
        let f = self.ui.field_focus?;
        let s = self.field_value(f).clone();
        let a = byte_at(&s, range_utf16.start);
        let b = byte_at(&s, range_utf16.end.max(range_utf16.start));
        Some(s[a..b].to_string())
    }

    fn selected_text_range(
        &mut self,
        _ignore_disabled_input: bool,
        _window: &mut Window,
        _cx: &mut Context<Self>,
    ) -> Option<UTF16Selection> {
        self.ui.field_focus?;
        Some(UTF16Selection {
            range: self.ui.field_sel.0..self.ui.field_sel.1,
            reversed: false,
        })
    }

    fn marked_text_range(
        &self,
        _window: &mut Window,
        _cx: &mut Context<Self>,
    ) -> Option<std::ops::Range<usize>> {
        self.ui.field_focus?;
        self.ui.field_marked.map(|(a, b)| a..b)
    }

    fn unmark_text(&mut self, _window: &mut Window, cx: &mut Context<Self>) {
        if self.ui.field_marked.take().is_some() {
            cx.notify();
        }
    }

    fn replace_text_in_range(
        &mut self,
        range_utf16: Option<std::ops::Range<usize>>,
        text: &str,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        let Some(f) = self.ui.field_focus else { return };
        let cur = self.field_value(f).clone();
        let range = range_utf16.map(|r| (r.start, r.end));
        let (next, caret) = apply_edit(&cur, range, text);
        *self.field_mut(f) = next;
        self.ui.field_sel = (caret, caret);
        self.ui.field_marked = None;
        self.after_field_edit(f);
        self.sync_field_scroll(window);
        cx.notify();
    }

    fn replace_and_mark_text_in_range(
        &mut self,
        range_utf16: Option<std::ops::Range<usize>>,
        new_text: &str,
        new_selected_range: Option<std::ops::Range<usize>>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        let Some(f) = self.ui.field_focus else { return };
        let cur = self.field_value(f).clone();
        // 合成中被替换的那段：优先用 range，其次用当前 marked，最后用选区
        let start = range_utf16
            .as_ref()
            .map(|r| r.start)
            .or(self.ui.field_marked.map(|m| m.0))
            .unwrap_or(self.ui.field_sel.0.min(self.ui.field_sel.1));
        let end = range_utf16
            .as_ref()
            .map(|r| r.end)
            .or(self.ui.field_marked.map(|m| m.1))
            .unwrap_or(self.ui.field_sel.0.max(self.ui.field_sel.1));
        let (next, caret) = apply_edit(&cur, Some((start, end)), new_text);
        *self.field_mut(f) = next;
        let len = utf16_len(new_text);
        if new_text.is_empty() {
            self.ui.field_marked = None;
            self.ui.field_sel = (caret, caret);
        } else {
            self.ui.field_marked = Some((start, start + len));
            let sel = match new_selected_range {
                Some(r) => (start + r.start.min(len), start + r.end.min(len)),
                None => (start + len, start + len),
            };
            let _ = caret;
            self.ui.field_sel = sel;
        }
        self.after_field_edit(f);
        self.sync_field_scroll(window);
        cx.notify();
    }

    fn bounds_for_range(
        &mut self,
        range_utf16: std::ops::Range<usize>,
        _element_bounds: Bounds<Pixels>,
        window: &mut Window,
        _cx: &mut Context<Self>,
    ) -> Option<Bounds<Pixels>> {
        let f = self.ui.field_focus?;
        let (x, y, w, _h) = self.ui.field_rect?;
        let value = self.field_value(f).clone();
        let wrap = (w - 18.).max(24.);
        let g = Geom::build(
            window,
            &value,
            self.ui.field_family,
            gpui::black().into(),
            wrap,
        );
        let pad_y = if f.tall() { 8. } else { 7. };
        let scroll = if f.tall() { self.ui.field_scroll } else { 0. };
        let byte = byte_at(&value, range_utf16.start);
        let p = g.pos_of(byte);
        Some(Bounds {
            origin: point(
                px(x + 9. + p.x.as_f32()),
                px(y + pad_y - scroll + p.y.as_f32()),
            ),
            size: size(px(2.), px(LH)),
        })
    }

    fn character_index_for_point(
        &mut self,
        _point: gpui::Point<Pixels>,
        _window: &mut Window,
        _cx: &mut Context<Self>,
    ) -> Option<usize> {
        None
    }

    fn text_length_utf16(
        &mut self,
        _window: &mut Window,
        _cx: &mut Context<Self>,
    ) -> Option<usize> {
        Some(
            self.ui
                .field_focus
                .map(|f| utf16_len(self.field_value(f)))?,
        )
    }

    fn set_selected_text_range(
        &mut self,
        range_utf16: std::ops::Range<usize>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        self.ui.field_sel = (range_utf16.start, range_utf16.end.max(range_utf16.start));
        self.sync_field_scroll(window);
        cx.notify();
    }

    fn text_input_configuration(
        &mut self,
        _window: &mut Window,
        _cx: &mut Context<Self>,
    ) -> TextInputConfiguration {
        TextInputConfiguration::default()
    }
}

/// 供设置页复用的小标签（输入框右侧的"当前值来自哪里"）。
pub fn hint(p: &Palette, text: impl Into<String>) -> Div {
    div()
        .text_size(px(11.))
        .text_align(TextAlign::Right)
        .text_color(p.dim)
        .child(text.into())
}

/// 把一次平台编辑落到字符串上：`range` 是 UTF-16 区间，`insert` 是替换文本。
/// 返回新字符串与新光标（UTF-16）。越界一律收敛，永远落在字符边界上。
pub fn apply_edit(cur: &str, range: Option<(usize, usize)>, insert: &str) -> (String, usize) {
    let total = utf16_len(cur);
    let (a, b) = match range {
        Some((a, b)) => (a.min(total), b.min(total).max(a.min(total))),
        None => (total, total),
    };
    let ba = byte_at(cur, a);
    let bb = byte_at(cur, b);
    let mut next = String::with_capacity(cur.len() + insert.len());
    next.push_str(&cur[..ba]);
    next.push_str(insert);
    next.push_str(&cur[bb..]);
    (next, a + utf16_len(insert))
}

impl AppState {
    /// 区域覆盖：`{"home.title": "自己的一句话"}` 这种扁平键值，空值/坏 JSON 直接回默认。
    pub fn region_text(&self, key: &str, default: &str) -> String {
        if self.prefs.region_json.trim().is_empty() {
            return default.to_string();
        }
        serde_json::from_str::<serde_json::Value>(&self.prefs.region_json)
            .ok()
            .and_then(|v| v.get(key).and_then(|x| x.as_str()).map(|s| s.to_string()))
            .filter(|s| !s.trim().is_empty())
            .unwrap_or_else(|| default.to_string())
    }

    /// 自定义 HTML 区块：去标签成段落，空内容返回 None（首页就不留空壳）。
    pub fn html_block(&self, p: &Palette) -> Option<Div> {
        let blocks = html_paragraphs(&self.prefs.html_override);
        if blocks.is_empty() {
            return None;
        }
        let mut body = div().flex().flex_col().gap(px(8.)).mt(px(18.));
        for line in blocks {
            body = body.child(
                div()
                    .text_size(px(13.))
                    .line_height(px(21.))
                    .text_color(p.muted)
                    .child(line),
            );
        }
        Some(
            div()
                .mt(px(26.))
                .pt(px(16.))
                .border_t_1()
                .border_color(p.line)
                .flex()
                .flex_col()
                .child(
                    div()
                        .text_size(px(11.))
                        .text_color(p.dim)
                        .child(crate::ui::tracked("CUSTOM BLOCK · 自定义区块")),
                )
                .child(body),
        )
    }
}

/// 极简 HTML → 文本：块级标签断段，其余标签剥掉，实体反转义最常见的几个。
fn html_paragraphs(html: &str) -> Vec<String> {
    let mut text = String::new();
    let mut in_tag = false;
    let mut chars = html.chars().peekable();
    while let Some(c) = chars.next() {
        match c {
            '<' => {
                let mut tag = String::new();
                while let Some(&n) = chars.peek() {
                    chars.next();
                    if n == '>' {
                        break;
                    }
                    tag.push(n);
                }
                let name = tag
                    .trim_start_matches('/')
                    .split_whitespace()
                    .next()
                    .unwrap_or("")
                    .to_lowercase();
                if matches!(
                    name.as_str(),
                    "p" | "div" | "br" | "h1" | "h2" | "h3" | "h4" | "li" | "ul" | "ol" | "section"
                ) {
                    text.push('\n');
                }
            }
            '>' => in_tag = false,
            _ => {
                if !in_tag {
                    text.push(c);
                }
            }
        }
    }
    text.replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&nbsp;", " ")
        .lines()
        .map(|l| l.trim().to_string())
        .filter(|l| !l.is_empty())
        .take(12)
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn utf16_offsets_land_on_char_boundaries() {
        assert_eq!(utf16_len("abc"), 3);
        assert_eq!(utf16_len("中文"), 2);
        assert_eq!(utf16_len("𝄞"), 2);
        assert_eq!(byte_at("abc", 0), 0);
        assert_eq!(byte_at("abc", 3), 3);
        assert_eq!(byte_at("abc", 9), 3);
        assert_eq!(byte_at("中文", 1), 3);
        assert_eq!(byte_at("𝄞x", 1), 0, "落在代理对中间要退回字符起点");
        assert_eq!(byte_at("𝄞x", 2), 4);
    }

    #[test]
    fn edits_insert_replace_and_delete_at_caret() {
        // 光标在末尾追加
        assert_eq!(apply_edit("abc", None, "d"), ("abcd".into(), 4));
        // 中间插入
        assert_eq!(apply_edit("abc", Some((1, 1)), "XY"), ("aXYbc".into(), 3));
        // 选中替换
        assert_eq!(apply_edit("abc", Some((1, 2)), "Z"), ("aZc".into(), 2));
        // 退格：平台发来 (n-1..n) + 空串
        assert_eq!(apply_edit("abc", Some((2, 3)), ""), ("ab".into(), 2));
        // 中文按 UTF-16 删一个字
        assert_eq!(apply_edit("中文稿", Some((1, 2)), ""), ("中稿".into(), 1));
        // 代理对整字删除，不会切出半个字符
        assert_eq!(apply_edit("𝄞x", Some((0, 2)), ""), ("x".into(), 0));
        // 区间反了/越界也要收敛
        assert_eq!(apply_edit("abc", Some((9, 2)), "!"), ("abc!".into(), 4));
    }

    #[test]
    fn html_blocks_strip_tags_and_split_paragraphs() {
        let v = html_paragraphs("<h3>标题</h3><p>第一段 &amp; 第二句</p><div>尾段</div>");
        assert_eq!(v, vec!["标题", "第一段 & 第二句", "尾段"]);
        assert!(html_paragraphs("   ").is_empty());
    }
}
