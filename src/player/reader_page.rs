//! 播放器覆盖层、底部浮层、单集页。
use crate::app::{AppState, Page, Sheet};
use crate::data::clock;
use crate::icons;
use crate::player::*;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{BoxShadow, Context, Div, div, px};
/// 阅读页一行：时间码、秒数、英文、中文、术语高亮窗口。
impl AppState {
    /// 阅读页：44px 阅读顶栏 + 720 版心逐句双语文字稿 + 底部控制条。
    pub fn page_reader(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let Some(ep) = self.current_episode().cloned() else {
            return div().child("没有正在播放的单集");
        };
        let duration = ep.seconds.max(1) as f32;
        // 借用稿子（不 clone）：这页也是每帧过一遍全部句子。
        // 先只借一下句数：下面要动 `ui`，长借会把 `&mut` 挡死。
        let total = self.cues_ref().len();
        // 「实时字幕提前量」：高亮按设置领先播放（真壳 1 分钟），0 就是只跟随播放
        let lead = self.prefs.advance_secs() as f32;
        let active = {
            let cues = self.cues_ref();
            cues.iter()
                .rposition(|c| c.t as f32 <= self.library.elapsed() + lead)
                // 一句读完就不再算当前句（真壳 `locateCue`：`t > speechEnd + 0.35` 返回 -1）。
                // 少了这一条，播到稿子末尾之后最后一句会一直亮着，逐词下划线就永远停在最后一个词。
                .filter(|&i| {
                    let c = &cues[i];
                    let next = cues.get(i + 1).map(|c| c.t as f32);
                    self.library.elapsed() + lead
                        <= words::speech_end(&c.words, c.t as f32, next, duration) + 0.35
                })
        };
        // 正文标记（真壳 `studyApplyWordMarks`）：术语表取一次，逐句做 1–6 词窗口匹配
        let terms = self.study_term_map();

        // ---- 逐句稿 ----
        // 这页的正文跟着整页滚（`#scroller`）。907 句全量摆出来以前要 199ms 一帧，症结
        // 不在节点数而在每帧 clone 整份稿子（`cues()`）+ `cue_index_at` 逐句再克隆一遍；
        // 借用化之后只要 ~6ms，不值得再为省这几毫秒去猜滚动坐标：实测这一页
        // `bounds_for_item` 给的是**内容坐标**而滚动容器给**窗口坐标**，两套口径混用
        // 会让行区间每帧漂移。播放器覆盖层（`reader_full`）的滚动 handle 是干净的，
        // 那边做了视口虚拟化，逐帧构树 0.3~0.7ms。
        let col_first = 0usize;
        let last = total;

        let icon_btn = |icon: &'static str, tip: &'static str| {
            let mut b = div()
                .relative()
                .size(px(30.))
                .rounded(p.r(6.))
                .flex()
                .items_center()
                .justify_center()
                .cursor_pointer()
                .child(self.rt.motion().hover_wash(
                    format!("rd-icon-{tip}"),
                    gpui::Hsla::from(p.panel),
                    p.r(6.),
                ));
            b = b.child(icons::icon(icon, 15., p.muted)).child(
                div()
                    .absolute()
                    .top(px(30.))
                    .text_size(px(9.))
                    .text_color(p.muted),
            );
            b
        };

        let mut top = div()
            .h(px(44.))
            .w_full()
            .flex()
            .items_center()
            .justify_between()
            .px(px(10.))
            .border_b_1()
            .border_color(p.line)
            .child(
                div()
                    .id("rd-back")
                    .relative()
                    .flex()
                    .items_center()
                    .gap(px(4.))
                    .px(px(8.))
                    .h(px(26.))
                    .rounded(p.r(5.))
                    .text_size(px(10.5))
                    .text_color(self.rt.motion().hover_color("rd-back", p.muted, p.ink))
                    .cursor_pointer()
                    .child(self.rt.motion().hover_probe("rd-back", "rd-back"))
                    .on_click(cx.listener(|this, _, _, cx| {
                        *this.ui.page_mut() = Page::Episode;
                        cx.notify();
                    }))
                    .child(icons::icon(
                        "chevron_left",
                        12.,
                        gpui::Rgba::from(self.rt.motion().hover_color("rd-back", p.muted, p.ink)),
                    ))
                    .child("主页"),
            )
            .child(
                div()
                    .text_size(px(9.))
                    .text_color(p.muted)
                    .child(ui::tracked("READING")),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(2.))
                    .child(
                        icon_btn("list", "剧集栏")
                            .id("rd-series")
                            .on_click(cx.listener(|this, _, _, cx| {
                                *this.ui.sheet_mut() = Some(Sheet::Chapters);
                                cx.notify();
                            })),
                    )
                    .child(
                        icon_btn("note", "笔记栏")
                            .id("rd-notes")
                            .on_click(cx.listener(|this, _, _, cx| {
                                *this.ui.page_mut() = Page::Notes;
                                cx.notify();
                            })),
                    )
                    .child(
                        icon_btn("headphones", "精听四步")
                            .id("rd-sharp")
                            .on_click(cx.listener(|this, _, _, cx| {
                                *this.ui.sheet_mut() = Some(Sheet::Intensive);
                                cx.notify();
                            })),
                    )
                    .child(
                        // 真壳 `#readerBookmarkBtn`：句级 ☆，`syncBookmarkBtn` 让 ±2s 内有书签时点亮
                        div()
                            .id("rd-clip")
                            .relative()
                            .size(px(30.))
                            .rounded(p.r(6.))
                            .flex()
                            .items_center()
                            .justify_center()
                            .cursor_pointer()
                            .child(self.rt.motion().hover_wash(
                                "rd-clip",
                                gpui::Hsla::from(p.panel),
                                p.r(6.),
                            ))
                            .child(icons::icon(
                                "bookmark",
                                15.,
                                if self.bookmark_on() {
                                    p.accent
                                } else {
                                    p.muted
                                },
                            ))
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.toggle_bookmark_cue(cx);
                                cx.notify();
                            })),
                    )
                    .child(
                        div()
                            .ml(px(8.))
                            .max_w(px(230.))
                            .overflow_hidden()
                            .text_size(px(9.))
                            .text_color(p.accent2)
                            .child(ui::tracked("NOW PLAYING")),
                    ),
            );

        if self.prefs.subtitles_on() {
            top = top.child(div());
        }

        // 阅读面板的五根滑杆真正落到排版上
        let scale = self.prefs.reader_scale() / 100.;
        let en_size = 21.5 * scale;
        let zh_size = 17.5 * scale;
        let lh_en = en_size * self.prefs.reader_lh();
        let lh_zh = zh_size * (self.prefs.reader_lh() - 0.08).max(1.3);
        let gap_y = 6. + self.prefs.reader_gap() / 2.;
        let pending = self.prefs.reader_pending() / 100.;
        let mut column = div()
            // `track_scroll` 挂在 `Stateful<Div>` 上（与阅读覆盖层那条列一样），要有 id
            .id("rdx-col")
            .flex()
            .flex_col()
            .w(px(self.prefs.reader_w()))
            .max_w_full()
            .min_w_0()
            .py(px(18.))
            // 只量几何，不抢滚动：整页滚动仍然归 `#scroller`
            .track_scroll(self.ui.reader_col());
        let cues = self.cues_ref();
        for (i, c) in cues
            .iter()
            .enumerate()
            .skip(col_first)
            .take(last.saturating_sub(col_first))
        {
            let is_active = Some(i) == active;
            let start = c.t as f32;
            let stamp = clock(start);
            let frac = if is_active {
                let next = cues.get(i + 1).map(|c| c.t as f32).unwrap_or(duration);
                ((self.library.elapsed() - start) / (next - start).max(1.)).clamp(0., 1.)
            } else {
                0.
            };
            let synth: Vec<crate::transcript::Word> = if c.words.is_empty() {
                c.en.split(' ')
                    .map(|w| crate::transcript::Word {
                        text: w.to_string(),
                        s: 0.,
                        e: 0.,
                    })
                    .collect()
            } else {
                Vec::new()
            };
            let words: &[crate::transcript::Word] =
                if c.words.is_empty() { &synth } else { &c.words };
            let marks = if terms.is_empty() {
                Vec::new()
            } else {
                let plain: Vec<String> = words.iter().map(|w| w.text.clone()).collect();
                mt_core::study_ai::match_terms(&plain, &terms)
            };
            // 逐词口径同 `reader_full`：当前词 = 最后一个起点已过的词，换词 160ms 渐亮
            let wstate = words::Words::new(words, self.library.elapsed(), frac);
            let idx = if is_active && self.prefs.word_mode() {
                wstate.index()
            } else {
                None
            };
            let seek_to = start;
            column = column.child(
                div()
                    .id(format!("cue-{}", i))
                    .relative()
                    .mx(px(-14.))
                    .px(px(14.))
                    .py(px(gap_y))
                    .rounded(p.r(8.))
                    .when(is_active, |el| el.bg(p.wash()))
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.set_elapsed(seek_to);
                        this.set_playing(true);
                        cx.notify();
                    }))
                    .child(
                        div()
                            .absolute()
                            .left(px(0.))
                            .top(px(16.))
                            .bottom(px(16.))
                            .w(px(2.))
                            .rounded(p.r(2.))
                            .bg(if is_active {
                                p.accent2
                            } else {
                                crate::theme::tokens::clear()
                            }),
                    )
                    .child(
                        div()
                            .flex()
                            .gap(px(12.))
                            .child(
                                div()
                                    .w(px(54.))
                                    .flex_shrink_0()
                                    .pt(px(7.))
                                    .text_size(px(9.5))
                                    .text_color(if is_active { p.accent2 } else { p.muted })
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
                                            .font_family(p.font())
                                            .text_size(px(en_size))
                                            .line_height(px(lh_en))
                                            .children(words.iter().enumerate().map(|(wi, w)| {
                                                // 真壳 `.word` 三态：已读满亮 / 当前词高亮带 / 未读按 `--pending-op` 压暗
                                                let cur = Some(wi) == idx;
                                                let level =
                                                    if is_active { wstate.level(wi) } else { 1. };
                                                // 逐词查词：真壳单词 span 上 stopPropagation 后 lookupWord(raw, at)，
                                                // 所以点词只开词面板、不 seek 整句（句子的 on_click 收不到这次 up）
                                                let raw = w.text.clone();
                                                let at = start as f64;
                                                // 生词本三态（真壳 .word.study-learning/-known/-ignored）：
                                                // 琥珀/绿下划线画在词上，忽略态整体再暗一档
                                                let st = self.library.study().status_of(&raw);
                                                let base_op = if is_active {
                                                    pending + (1. - pending) * level
                                                } else {
                                                    1.
                                                };
                                                super::wordpanel::word_term_mark(
                                                    div()
                                                        .id(("rd-w", wi))
                                                        .pr(px(4.))
                                                        .cursor_pointer()
                                                        .child(
                                                            div()
                                                                .relative()
                                                                .text_color(if cur {
                                                                    p.bright
                                                                } else if is_active {
                                                                    p.ink
                                                                } else {
                                                                    p.muted
                                                                })
                                                                .child(w.text.clone())
                                                                // 与 `reader_full` 同一口径：实心条，别用 1px 边框
                                                                .when(cur, |d| {
                                                                    d.child(
                                                                        div()
                                                                            .absolute()
                                                                            .left(px(0.))
                                                                            .right(px(0.))
                                                                            .bottom(px(-1.))
                                                                            .h(px(2.))
                                                                            .bg(p.word_band()),
                                                                    )
                                                                }),
                                                        ),
                                                    p,
                                                    st,
                                                    marks.get(wi).and_then(|m| m.as_ref()),
                                                    base_op,
                                                )
                                                // 真壳 v.stopPropagation()：GPUI 里必须在 mousedown 阶段停掉，
                                                // 父级（整句 seek）才不会记录这次按下、更不会 emit click
                                                .on_mouse_down(
                                                    gpui::MouseButton::Left,
                                                    cx.listener(
                                                        |_, _: &gpui::MouseDownEvent, _, cx| {
                                                            cx.stop_propagation()
                                                        },
                                                    ),
                                                )
                                                .on_click(cx.listener(move |this, _, _, cx| {
                                                    this.word_open(&raw, Some(at), cx);
                                                }))
                                            })),
                                    )
                                    .child(
                                        div()
                                            .mt(px(2.))
                                            .text_size(px(zh_size))
                                            .line_height(px(lh_zh))
                                            .text_color(if self.prefs.bilingual() {
                                                p.muted
                                            } else {
                                                crate::theme::tokens::clear()
                                            })
                                            .child(c.zh.clone().unwrap_or_default()),
                                    ),
                            ),
                    ),
            );
        }

        div()
            .flex()
            .flex_col()
            .w_full()
            // 底部控制条 56px + 呼吸空间，别让最后一句压在条子下面
            .pb(px(184.))
            .child(top)
            .child(
                div()
                    .w_full()
                    .flex()
                    .flex_col()
                    .items_center()
                    .child(column),
            )
    }

    /// 阅读页底部固定控制条（进页面时压在内容上方，不参与滚动）。
    /// 原型 `.rd-bar`：margin 0 12 12 / h 60 / r 20 / 顶部 2.5px 进度线，
    /// 顺序固定为「时间 → ↺15 → ▶48 → ↺30 → 弹性空 → 收起」。
    pub fn reader_bar(&self, p: &Palette, left: f32, width: f32, cx: &mut Context<Self>) -> Div {
        let Some(ep) = self.current_episode().cloned() else {
            return div();
        };
        let frac = (self.library.elapsed() / ep.seconds.max(1) as f32).clamp(0., 1.);
        let round = |id: &'static str, size: f32, filled: bool, icon: &'static str, p: &Palette| {
            div()
                .id(id)
                .size(px(size))
                .rounded_full()
                .when(filled, |d| d.bg(p.ink))
                .when(!filled, |d| d.bg(p.ink.opacity(0.06)))
                .flex()
                .items_center()
                .justify_center()
                .cursor_pointer()
                .child(icons::icon(
                    icon,
                    size * 0.45,
                    if filled { p.bg } else { p.ink },
                ))
        };
        // 真壳桌面底栏：图标 + 「-15″ / +30″」小字（不是纯图标圆钮）
        let skip = |id: &'static str, icon: &'static str, label: &'static str, p: &Palette| {
            div()
                .id(id)
                .relative()
                .flex()
                .items_center()
                .gap(px(4.))
                .h(px(34.))
                .px(px(8.))
                .rounded(p.r(6.))
                .cursor_pointer()
                .child(self.rt.motion().hover_wash(
                    format!("rd-skip-{id}"),
                    gpui::Hsla::from(p.ink.opacity(0.06)),
                    p.r(6.),
                ))
                .child(icons::icon(icon, 15., p.ink))
                .child(
                    div()
                        .font_family("Consolas")
                        .text_size(px(10.5))
                        .text_color(p.muted)
                        .child(label),
                )
        };
        div()
            .absolute()
            .bottom(px(12.))
            .left(px(left + 12.))
            .right(px(12.))
            .h(px(60.))
            .flex()
            .items_center()
            .gap(px(2.))
            .px(px(6.))
            .rounded(px(20.))
            .bg(p.panel)
            .border_1()
            .border_color(p.hair())
            .shadow(if p.sharp {
                Vec::new()
            } else {
                vec![BoxShadow::new(px(0.), px(6.), p.shadow().into()).blur_radius(px(22.))]
            })
            .child(
                div()
                    .absolute()
                    .top(px(0.))
                    .left_0()
                    .right_0()
                    .h(px(2.5))
                    .bg(p.line2)
                    .child(
                        div()
                            .h_full()
                            .w(px((width - left - 24.) * frac))
                            .bg(p.accent),
                    ),
            )
            .child(
                div()
                    .flex_none()
                    .px(px(8.))
                    .text_size(px(12.))
                    .text_color(p.soft)
                    .child(clock(self.library.elapsed())),
            )
            .child(
                skip("rb-back15", "back15", "-15\u{2033}", p).on_click(cx.listener(
                    |this, _, _, cx| {
                        this.skip_by(-15.);
                        cx.notify();
                    },
                )),
            )
            .child(
                round(
                    "rb-play",
                    48.,
                    true,
                    if self.library.playing() {
                        "pause"
                    } else {
                        "play"
                    },
                    p,
                )
                .on_click(cx.listener(|this, _, _, cx| {
                    this.toggle_play();
                    cx.notify();
                })),
            )
            .child(
                skip("rb-fwd30", "fwd30", "+30\u{2033}", p).on_click(cx.listener(
                    |this, _, _, cx| {
                        this.skip_by(30.);
                        cx.notify();
                    },
                )),
            )
            .child(div().flex_1())
            .child(
                div()
                    .id("rb-collapse")
                    .relative()
                    .size(px(34.))
                    .rounded_full()
                    .flex()
                    .items_center()
                    .justify_center()
                    .cursor_pointer()
                    .child(self.rt.motion().hover_wash(
                        "rb-collapse",
                        gpui::Hsla::from(p.ink.opacity(0.06)),
                        px(999.),
                    ))
                    .on_click(cx.listener(|this, _, _, cx| {
                        *this.ui.page_mut() = Page::Episode;
                        cx.notify();
                    }))
                    .child(icons::icon("chevron_down", 17., p.muted)),
            )
    }
}
