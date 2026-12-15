//! 播放器覆盖层、底部浮层、单集页。
use crate::app::{AppState, Sheet};
use crate::data::clock;
use crate::icons;
use crate::layout::{READER_COMFY, READER_FOLLOW_AT};
use crate::pages::MONO;
use crate::player::*;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Context, Div, Window, div, px, rgba};
/// 阅读页一行：时间码、秒数、英文、中文、术语高亮窗口。
type CueRow = (String, f32, String, String, Vec<(String, f64, f64)>);
impl AppState {
    /// 播控台的播放页（真壳 `body.player-open` 那一屏）：
    /// 44 顶部条（← 主页 / 剧集 笔记 精听 / ⓘ 窗钮）→ 760 宽逐句稿 → 95 贴底 dock。
    /// 实测量测（1067×700）：顶部条 y62..106，正文列 x153.5..913.5、pt60，
    /// cue 为 `padding 16 0 16 26`、时间码 11px 在左 65 列、英文 16/30，dock 95（时间轴 40 + 主体 55）。
    pub fn reader_full(
        &mut self,
        p: &Palette,
        _window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Div {
        let Some(ep) = self.current_episode().cloned() else {
            return div().child("没有正在播放的单集");
        };
        let duration = ep.seconds.max(1) as f32;
        // 正文标记（真壳 `studyApplyWordMarks`）：术语表只取一次，逐句做 1–6 词窗口匹配。
        let terms = self.study_term_map();
        let cues: Vec<CueRow> = self
            .cues()
            .iter()
            .map(|c| {
                (
                    clock(c.t as f32),
                    c.t as f32,
                    c.en.clone(),
                    c.zh.clone().unwrap_or_default(),
                    c.words.iter().map(|w| (w.text.clone(), w.s, w.e)).collect(),
                )
            })
            .collect();
        let active = cues
            .iter()
            .rposition(|(_, start, _, _, _)| *start <= self.library.elapsed);
        // 读完了就不再算「当前句」（真壳 `locateCue`：`t > speechEnd + 0.35` 返回 -1）。
        // 少了这一条，播到稿子末尾之后最后一句会一直亮着，下划线也就永远停在那儿。
        let t = self.library.elapsed;
        let active = active.filter(|&i| {
            let (_, start, _, _, tw) = &cues[i];
            let next = cues.get(i + 1).map(|c| c.1);
            t <= words::speech_end(tw, *start, next, duration) + 0.35
        });
        // 跟随滚动：当前句变了才认一次，别每帧抢用户的手动滚动（真壳 `scrollCue` 的 edge 模式）
        if self.ui.reader_cue != active {
            self.ui.reader_cue = active;
            // 换句时排一个「待摆正」：本帧先最小滚动兜底（首帧行几何还没量），下一帧量到了再落位
            self.ui.reader_anchor = active;
        }
        if self.ui.reader_anchor == active {
            if let Some(a) = active {
                // 滚动容器的第 0 个子节点是顶部留白，cues 从 1 开始
                let ix = a + 1;
                match self.ui.reader_scroll.bounds_for_item(ix) {
                    Some(row) => {
                        // 真壳 `scrollCue` 桌面档是 edge：只有当前句快跑出舒适带才动，
                        // 否则每换一句都把句子拽回同一高度，读起来是「整页在抽搐」。
                        let boxr = self.ui.reader_scroll.bounds();
                        let mut off = self.ui.reader_scroll.offset();
                        // 屏幕 y = 容器 top + offset.y + 行 top
                        let screen_top = boxr.top() + off.y + row.top();
                        let h = boxr.size.height;
                        let comfy = screen_top >= boxr.top() + h * READER_COMFY.0
                            && screen_top <= boxr.top() + h * READER_COMFY.1;
                        if !comfy {
                            // 参考帧里当前句在视口 38% 高度（中偏上），视线不用上下追
                            off.y = boxr.top() + h * READER_FOLLOW_AT - row.top();
                            // `max_offset()` 给的是可滚动的正幅值，真实下界是它的负数
                            let floor = -self.ui.reader_scroll.max_offset().y;
                            off.y = off.y.clamp(floor, px(0.));
                            self.ui.reader_scroll.set_offset(off);
                        }
                        self.ui.reader_anchor = None;
                    }
                    None => self.ui.reader_scroll.scroll_to_item(ix),
                }
            } else {
                self.ui.reader_anchor = None;
            }
        }

        let top = self.reader_full_top(p, cx);
        // ---- 逐句稿 ----
        // 滚动容器**自己**装 cue 行（不再套一层 column）：`scroll_to_item(i)` 按「滚动容器的第 i 个
        // 直接子节点」定位，所以顶部留白算第 0 个、cue 从 1 开始，跟随滚动才落得准。
        let mut column = div()
            .id("rdx-scroll")
            .flex_1()
            .min_h_0()
            .overflow_y_scroll()
            .track_scroll(&self.ui.reader_scroll)
            .flex()
            .flex_col()
            .items_center();
        column = column.child(div().h(px(68.)).flex_none());
        for (i, (stamp, start, en, zh, tw)) in cues.iter().enumerate() {
            let is_active = Some(i) == active;
            let words: Vec<(String, f64, f64)> = if tw.is_empty() {
                en.split(' ').map(|w| (w.to_string(), 0., 0.)).collect()
            } else {
                tw.clone()
            };
            let plain: Vec<String> = words.iter().map(|(w, _, _)| w.clone()).collect();
            let marks = mt_core::study_ai::match_terms(&plain, &terms);
            // 句内进度：当前句从自己起点推进到下一句起点；非当前句给 0（不参与逐词）
            let frac = if is_active {
                let next = cues.get(i + 1).map(|c| c.1).unwrap_or(duration);
                ((t - start) / (next - start).max(1.)).clamp(0., 1.)
            } else {
                0.
            };
            let wstate = words::Words::new(&words, t, frac);
            // 逐句模式（设置里关掉逐词）：整句点亮、不画词级下划线
            let idx = if is_active && self.prefs.word_mode {
                wstate.index()
            } else {
                None
            };
            let seek_to = *start;
            column = column.child(
                div()
                    .id(format!("rdx-cue-{}", i))
                    .relative()
                    .w(px(760.))
                    .flex_none()
                    .flex()
                    .py(px(16.5))
                    .pl(px(26.))
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.set_elapsed(seek_to);
                        this.set_playing(true);
                        cx.notify();
                    }))
                    .child(
                        div()
                            .absolute()
                            .left(px(-8.))
                            .top(px(16.))
                            .bottom(px(16.))
                            .w(px(2.))
                            .bg(if is_active {
                                p.accent
                            } else {
                                rgba(0x00000000)
                            }),
                    )
                    .child(
                        div()
                            .w(px(65.))
                            .flex_none()
                            .pt(px(5.))
                            .font_family("Consolas")
                            .text_size(px(11.))
                            .text_color(if is_active { p.soft } else { p.dim })
                            .child(stamp.to_string()),
                    )
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .child(
                                div()
                                    .flex()
                                    .flex_wrap()
                                    .flex_1()
                                    .min_w_0()
                                    .font_family("Segoe UI")
                                    .text_size(px(16.))
                                    .children(words.iter().enumerate().map(|(wi, w)| {
                                        // 真壳 `.word` 三态：已读满亮 / 当前词带高亮带 / 未读降不透明度，
                                        // 换词时 160ms 线性过渡（`words::Words` 出帧系数，这里插值）
                                        let on = Some(wi) == idx;
                                        let level = if is_active { wstate.level(wi) } else { 1. };
                                        let alpha = if is_active {
                                            self.prefs.reader_pending / 100.
                                                + (1. - self.prefs.reader_pending / 100.) * level
                                        } else {
                                            1.
                                        };
                                        // 点词查词（真壳长按/选中 → lookupWord(raw, at)）：
                                        // 词的起点时间戳一起传，面板里给「本词 12:45」胶囊
                                        let text = w.0.clone();
                                        let at = w.1;
                                        // 生词本三态 + 术语表记号（真壳 `.word.study-*` / `.word.vocab-mark`）
                                        let st = self.library.study.status_of(&w.0);
                                        super::wordpanel::word_term_mark(
                                            div()
                                                .id(("rdx-w", wi))
                                                // 词间距用 padding 给，高亮带只罩住词本身（真壳 band 不含空格）
                                                .pr(px(4.))
                                                .cursor_pointer()
                                                .child(
                                                    div()
                                                        .relative()
                                                        .py(px(3.))
                                                        .text_color(if on {
                                                            p.bright
                                                        } else if is_active {
                                                            p.ink
                                                        } else {
                                                            p.soft
                                                        })
                                                        .child(w.0.clone())
                                                        // 高亮带用**实心块**而不是 border：1px 级的边框在
                                                        // 150% 缩放下会被分摊成三行半透明，看起来很脏
                                                        .when(on, |d| {
                                                            d.child(
                                                                div()
                                                                    .absolute()
                                                                    .left(px(0.))
                                                                    .right(px(0.))
                                                                    .bottom(px(2.))
                                                                    .h(px(2.))
                                                                    .bg(p.word_band()),
                                                            )
                                                        }),
                                                ),
                                            p,
                                            st,
                                            marks.get(wi).and_then(|m| m.as_ref()),
                                            alpha,
                                        )
                                        .on_mouse_down(
                                            gpui::MouseButton::Left,
                                            cx.listener(|_, _: &gpui::MouseDownEvent, _, cx| {
                                                cx.stop_propagation()
                                            }),
                                        )
                                        .on_click(
                                            cx.listener(move |this, _, _, cx| {
                                                this.word_open(&text, Some(at), cx);
                                            }),
                                        )
                                    })),
                            )
                            .when(self.prefs.bilingual && !zh.is_empty(), |d| {
                                d.child(
                                    div()
                                        .mt(px(2.))
                                        .font_family("Microsoft YaHei")
                                        .text_size(px(14.))
                                        .line_height(px(24.))
                                        .text_color(if is_active { p.soft } else { p.dim })
                                        .child(zh.to_string()),
                                )
                            }),
                    ),
            );
        }

        // ---- 贴底 95 dock：时间轴 40 + 主体 55 ----
        let frac = (self.library.elapsed / duration).clamp(0., 1.);
        let ctrl = |id: &'static str, icon: &'static str, size: f32| {
            div()
                .id(id)
                .relative()
                .size(px(32.))
                .flex()
                .items_center()
                .justify_center()
                .rounded(p.r(6.))
                .cursor_pointer()
                .child(crate::motion::hover_wash(
                    id,
                    gpui::Hsla::from(p.wash()),
                    p.r(6.),
                ))
                .child(icons::icon(icon, size, p.ink))
        };
        // 真壳 `.dockquickbtn`：11px / padding 0 8 / 1px 边 #212728（line2）
        // 真壳 `.dockquickbtn`：直角、line2 描边、mono 11；`.on`（aria-pressed）
        // 是 accent-ink 字 + 52% accent 描边 + 7% accent 底。
        let chip = |label: String, on: bool| {
            let key = format!("dock-chip-{label}");
            div()
                .h(px(30.))
                .px(px(8.))
                .flex()
                .items_center()
                .justify_center()
                .rounded(px(0.))
                .border_1()
                .border_color(crate::motion::hover_color(
                    &key,
                    if on { p.accent.opacity(0.52) } else { p.line2 },
                    p.accent_ink,
                ))
                .when(on, |d| d.bg(p.accent.opacity(0.07)))
                .text_size(px(11.))
                .font_family(MONO)
                .text_color(if on { p.accent } else { p.soft })
                .cursor_pointer()
                .relative()
                .child(label)
                .child(crate::motion::hover_probe(key.clone(), key))
        };
        let dock = div()
            .h(px(95.))
            .flex_none()
            .w_full()
            .flex()
            .flex_col()
            .bg(p.panel)
            .border_t_1()
            .border_color(p.line)
            .child(
                div()
                    .h(px(40.))
                    .flex_none()
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .pl(px(24.))
                    .pr(px(48.))
                    .child(
                        div()
                            .font_family("Consolas")
                            .text_size(px(11.))
                            .text_color(p.soft)
                            .child(clock(self.library.elapsed)),
                    )
                    .child(
                        div()
                            .relative()
                            .flex_1()
                            .h(px(14.))
                            .flex()
                            .items_center()
                            .child(
                                div()
                                    .relative()
                                    .w_full()
                                    .h(px(2.))
                                    .rounded(px(1.))
                                    .bg(p.line2)
                                    .child(
                                        // 已播部分按百分比铺开（铺满轨道宽度的 frac）
                                        div()
                                            .absolute()
                                            .left(px(0.))
                                            .top(px(0.))
                                            .bottom(px(0.))
                                            .w(gpui::relative(frac))
                                            .rounded(px(1.))
                                            .bg(p.accent),
                                    ),
                            ),
                    )
                    .child(
                        div()
                            .font_family("Consolas")
                            .text_size(px(11.))
                            .text_color(p.dim)
                            .child(clock(duration)),
                    ),
            )
            .child(
                div()
                    .flex_1()
                    .min_h_0()
                    .flex()
                    .items_center()
                    .pl(px(24.))
                    .pr(px(48.))
                    .gap(px(14.))
                    .child(
                        div()
                            .size(px(46.))
                            .flex_none()
                            .rounded(p.r(6.))
                            .overflow_hidden()
                            .child(ui::cover(ui::initial_of(&ep.show), 46., &ep.id, 6.)),
                    )
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .min_w_0()
                            .gap(px(3.))
                            .child(
                                div()
                                    .text_size(px(15.))
                                    .font_weight(gpui::FontWeight::SEMIBOLD)
                                    .text_color(p.ink)
                                    .whitespace_nowrap()
                                    .overflow_hidden()
                                    .child(ep.title.clone()),
                            )
                            .child(
                                div()
                                    .text_size(px(10.))
                                    .text_color(p.dim)
                                    .whitespace_nowrap()
                                    .overflow_hidden()
                                    .child({
                                        // 真壳这行是「节目 · #N · YYYY/MM/DD 词级」
                                        let num = ep
                                            .title
                                            .strip_prefix("Case ")
                                            .and_then(|rest| rest.split_once(':'))
                                            .map(|(n, _)| n.trim().to_string());
                                        let (y, m, d) = ep.stamp;
                                        let mut line = ui::tracked(&ep.show.to_uppercase());
                                        if let Some(n) = num {
                                            line.push_str(&format!(" · #{}", n));
                                        }
                                        line.push_str(&format!(" · {:04}/{:02}/{:02}", y, m, d));
                                        line.push_str(" 词级");
                                        line
                                    }),
                            ),
                    )
                    .child(div().flex_1())
                    .child(
                        // 真壳底部条顺序：‹ / −15″ / 播放 / +30″ / › / 分隔 / 逐词 / 1× / EN / 摘录 / ⋯
                        div()
                            .flex()
                            .items_center()
                            .gap(px(8.))
                            .child(ctrl("rdx-prev", "chevron_left", 16.).on_click(cx.listener(
                                |this, _, _, cx| {
                                    this.prev_episode();
                                    cx.notify();
                                },
                            )))
                            .child(
                                div()
                                    .id("rdx-back15")
                                    .relative()
                                    .h(px(30.))
                                    .px(px(6.))
                                    .flex()
                                    .items_center()
                                    .justify_center()
                                    .font_family(MONO)
                                    .text_size(px(11.))
                                    .text_color(crate::motion::hover_color(
                                        "rdx-back15",
                                        p.muted,
                                        p.ink,
                                    ))
                                    .cursor_pointer()
                                    .child(crate::motion::hover_probe("rdx-back15", "rdx-back15"))
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        this.skip_by(-15.);
                                        cx.notify();
                                    }))
                                    .child("-15\u{2033}"),
                            ),
                    )
                    .child(
                        div()
                            .id("rdx-play")
                            .w(px(44.))
                            .h(px(44.))
                            .flex_none()
                            .flex()
                            .items_center()
                            .justify_center()
                            .rounded(p.r(7.))
                            .bg(p.accent)
                            .cursor_pointer()
                            .child(icons::icon(
                                if self.library.playing {
                                    "pause"
                                } else {
                                    "play"
                                },
                                16.,
                                p.bg,
                            ))
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.toggle_play();
                                cx.notify();
                            })),
                    )
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(3.))
                            .child(
                                div()
                                    .id("rdx-fwd30")
                                    .relative()
                                    .h(px(30.))
                                    .px(px(6.))
                                    .flex()
                                    .items_center()
                                    .justify_center()
                                    .font_family(MONO)
                                    .text_size(px(11.))
                                    .text_color(crate::motion::hover_color(
                                        "rdx-fwd30",
                                        p.muted,
                                        p.ink,
                                    ))
                                    .cursor_pointer()
                                    .child(crate::motion::hover_probe("rdx-fwd30", "rdx-fwd30"))
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        this.skip_by(30.);
                                        cx.notify();
                                    }))
                                    .child("+30\u{2033}"),
                            )
                            .child(ctrl("rdx-next", "chevron_right", 16.).on_click(cx.listener(
                                |this, _, _, cx| {
                                    this.next_episode();
                                    cx.notify();
                                },
                            ))),
                    )
                    .child(div().w(px(6.)))
                    .child(div().w(px(1.)).h(px(20.)).bg(p.line2))
                    .child(
                        chip(
                            if self.prefs.word_mode {
                                "逐词".into()
                            } else {
                                "逐句".into()
                            },
                            !self.prefs.word_mode,
                        )
                        .id("rdx-chip-word")
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.prefs.word_mode = !this.prefs.word_mode;
                            this.save();
                            cx.notify();
                        })),
                    )
                    .child(
                        chip(
                            format!(
                                "{}×",
                                if (self.prefs.speed - self.prefs.speed.round()).abs() < 0.01 {
                                    format!("{}", self.prefs.speed.round() as i32)
                                } else {
                                    format!("{}", self.prefs.speed)
                                }
                            ),
                            false,
                        )
                        .id("rdx-chip-speed")
                        .on_click(cx.listener(|this, _, _, cx| {
                            // 真壳 DOCK_RATES = [1, 1.25, 1.5, 1.75, 2, 0.75]，点一下顺延一格
                            const RATES: [f32; 6] = [1., 1.25, 1.5, 1.75, 2., 0.75];
                            let at = RATES
                                .iter()
                                .position(|r| (this.prefs.speed - r).abs() < 0.01);
                            this.prefs.speed =
                                RATES[(at.map(|i| i + 1).unwrap_or(0)) % RATES.len()];
                            this.save();
                            cx.notify();
                        })),
                    )
                    .child(
                        chip(
                            if self.prefs.bilingual {
                                "双语".into()
                            } else if self.prefs.lang == "zh" {
                                "中文".into()
                            } else {
                                "EN".into()
                            },
                            self.prefs.bilingual,
                        )
                        .id("rdx-chip-lang")
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.prefs.bilingual = !this.prefs.bilingual;
                            this.save();
                            cx.notify();
                        })),
                    )
                    .child(
                        // 真壳 `.btn.ghost.dst-dock`：12px / padding 0 14 / 边 #2b3132（line）
                        div()
                            .id("rdx-clip")
                            .relative()
                            .h(px(30.))
                            .px(px(14.))
                            .flex()
                            .items_center()
                            .gap(px(6.))
                            .rounded(p.r(6.))
                            .border_1()
                            .border_color(crate::motion::hover_color(
                                "rdx-clip",
                                p.line,
                                p.accent_ink,
                            ))
                            .text_size(px(12.))
                            .text_color(p.soft)
                            .cursor_pointer()
                            .child(crate::motion::hover_probe("rdx-clip", "rdx-clip"))
                            .child(icons::icon("note", 12., p.soft))
                            .child(if self.library.excerpts.is_empty() {
                                "摘录".to_string()
                            } else {
                                format!("摘录 {}", self.library.excerpts.len())
                            })
                            .on_click(cx.listener(|this, _, _, cx| {
                                // 真壳这里是 distill 插件的「✂ 摘录」（收进摘录本），
                                // 不是句级书签（书签在句旁 ☆）
                                this.excerpt_capture(cx);
                                cx.notify();
                            })),
                    )
                    .child(ctrl("rdx-more", "more", 16.).on_click(cx.listener(
                        |this, _, _, cx| {
                            this.ui.sheet = Some(Sheet::Tools);
                            cx.notify();
                        },
                    ))),
            );

        div()
            .relative()
            .flex()
            .flex_col()
            .flex_1()
            .min_w_0()
            .min_h_0()
            .bg(p.bg)
            .child(top)
            // 列尾留白：最后一句别贴着 dock（原 `.pb(96)`）
            .child(column.child(div().h(px(96.)).flex_none()))
            .child(dock)
    }
}
