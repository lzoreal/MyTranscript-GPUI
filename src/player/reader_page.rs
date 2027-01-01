//! 播放器覆盖层、底部浮层、单集页。
use crate::app::{AppState, Page, Sheet};
use crate::data::clock;
use crate::icons;
use crate::player::*;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{BoxShadow, Context, Div, Window, div, px};
/// 阅读页一行：时间码、秒数、英文、中文、术语高亮窗口。
impl AppState {
    /// 阅读页：44px 阅读顶栏 + 720 版心逐句双语文字稿 + 底部控制条。
    pub fn page_reader(&mut self, p: &Palette, window: &mut Window, cx: &mut Context<Self>) -> Div {
        let Some(ep) = self.current_episode().cloned() else {
            return self.reader_empty_state(p, cx);
        };
        let duration = ep.seconds.max(1) as f32;
        let poster = p.pack.poster();
        // 借用稿子（不 clone）：这页也是每帧过一遍全部句子。
        // 先只借一下句数：下面要动 `ui`，长借会把 `&mut` 挡死。
        let total = self.cues_ref().len();
        // 「按说话人浏览」筛选：只认当前稿子里真实存在的说话人，换集后旧筛选自动失效
        // （真正切集时 play_current 还会清空它）。
        let spk_filter: Option<u16> = self.ui.speaker_filter().filter(|id| {
            self.rt
                .doc()
                .as_ref()
                .is_some_and(|d| d.speakers.iter().any(|s| s.id == *id))
        });
        // 当前句只按真实播放位置定位（真壳 `locateCue(t)`）：`实时字幕提前量`
        // 是实时识别让识别跑到播放前面的秒数，不参与普通文字稿的逐句/逐词高亮；
        // 之前把 lead 加到高亮时间上，设为 1 分钟时当前句会抢先 1 分钟、当前词永远对不上音频。
        let t_now = self.library.elapsed();
        let active = {
            let cues = self.cues_ref();
            cues.iter()
                .rposition(|c| c.t as f32 <= t_now)
                // 一句读完就不再算当前句（真壳 `locateCue`：`t > speechEnd + 0.35` 返回 -1）。
                // 少了这一条，播到稿子末尾之后最后一句会一直亮着，逐词下划线就永远停在最后一个词。
                .filter(|&i| {
                    let c = &cues[i];
                    let next = cues.get(i + 1).map(|c| c.t as f32);
                    t_now <= words::speech_end(&c.words, c.t as f32, next, duration) + 0.35
                })
        };
        // 正文标记（真壳 `studyApplyWordMarks`）：术语表取一次，逐句做 1–6 词窗口匹配
        let terms = self.study_term_map();

        // ---- 逐句稿：视口虚拟化 ----
        // 这页跟着整页 `#scroller` 滚，1300+ 句、上万词全量摆出来实测构树 18.7ms/帧
        // （30fps 心跳只剩一半余量做排版绘制，播放时肉眼可见掉帧）。借用了以后仍然
        // 这么贵：贵在每个词一个可点节点 × 一万个。这里只摆视口（上下各留 480px
        // 余量）里的行，上下用实测行高占位，滚动行程/点击命中与全量一致。
        // 几何口径：`#scroller`（`ui.scroll()`）的 bounds 是它在窗口里的布局位置，
        // offset 是当前滚动位移；正文列 `reader_col` 的 bounds / bounds_for_item 也是
        // 同一套 taffy 布局坐标（不随滚动变）。所以「当前可见的内容带」= 视口 bounds
        // 整体平移滚动量，再减掉列顶的布局 y 换算成相对列顶的偏移。
        const PAD: f32 = 480.;
        // 正文列的上下内距（`.py(px(18.))`），算占位和可见带时都要带上。
        const COL_PY: f32 = 18.;
        let vb = self.ui.scroll().bounds();
        let col_b = self.ui.reader_col().bounds();
        let off_y: f32 = (-self.ui.scroll().offset().y).into();
        let vp_h: f32 = vb.size.height.into();
        let width: f32 = vb.size.width.into();
        // 键里带正文列的实测宽度：播放器覆盖层罩住时列被压成 0 宽，每个词各占一行、
        // 行高能到 800px —— 和正常(width 720)完全是两张表，不能共用。
        let col_w: f32 = col_b.size.width.into();
        let key = format!(
            "page:{}@{:.0}:{:.0}:{:.0}:{:.2}:{:.1}:{}",
            ep.id,
            width,
            col_w,
            self.prefs.reader_scale(),
            self.prefs.reader_lh(),
            self.prefs.reader_gap(),
            self.prefs.bilingual()
        );
        let key_set = !self.ui.reader_page_for().is_empty();
        if self.ui.reader_page_rows().len() != total
            || (width > 1. && key_set && self.ui.reader_page_for() != &key)
        {
            *self.ui.reader_page_rows_mut() = vec![0.; total];
        }
        if width > 1. {
            *self.ui.reader_page_for_mut() = key;
        }
        // 上一帧摆出来的行，这一帧从 `reader_col` 记下的子节点几何回填实测行高。
        // 首个子节点是顶部占位，所以第 j 行的子节点下标是 j + 1。
        let (prev_from, prev_to) = self.ui.reader_page_span();
        if prev_to > prev_from && spk_filter.is_none() {
            let col = self.ui.reader_col();
            let got: Vec<(usize, f32)> = (prev_from..prev_to)
                .filter_map(|i| {
                    let b = col.bounds_for_item(i - prev_from + 1)?;
                    let h: f32 = b.size.height.into();
                    (h > 1.).then_some((i, h))
                })
                .collect();
            let table = self.ui.reader_page_rows_mut();
            for (i, h) in got {
                if let Some(slot) = table.get_mut(i) {
                    *slot = h;
                }
            }
        }
        // 海报墙阅读页：播放/切句时把当前句滚到视口中上部（真壳 transcript 跟随效果）。
        // 只在当前句下标变化时触发一次，用户手动往上翻不会被强行拽回。
        let col_top = f32::from(col_b.top()) + COL_PY;
        let pending_goal = self.ui.reader_follow_goal();
        if pending_goal.abs() > 1. {
            let cur_off = f32::from(self.ui.scroll().offset().y);
            if (pending_goal - cur_off).abs() > 1. {
                self.ui
                    .scroll()
                    .set_offset(gpui::point(gpui::px(0.), gpui::px(pending_goal)));
                // 渲染期 notify 会被忽略；等这一帧的滚动偏移落地后下一帧再重排虚拟区间
                cx.on_next_frame(window, |_this, _w, cx| cx.notify());
            } else {
                *self.ui.reader_follow_goal_mut() = 0.;
            }
        }
        let dock_safe = if poster {
            crate::layout::FOLIA_DOCK_SAFE
        } else {
            0.
        };
        let follow_target = || -> f32 {
            let usable_h = (vp_h - dock_safe).max(140.);
            f32::from(vb.top()) + usable_h * 0.36
        };
        if poster && total > 0 && vp_h > 100. && self.ui.reader_follow() != active {
            let mut want = None;
            if let Some(a) = active.filter(|a| *a < total) {
                let heights = vrows::Rows::new(self.ui.reader_page_rows());
                if heights.usable() {
                    let mut row_y = 0.;
                    for i in 0..a {
                        row_y += heights.get(i);
                    }
                    let cur_y = col_top + row_y;
                    let target = follow_target();
                    let old_off = f32::from(self.ui.scroll().offset().y);
                    let max_off = f32::from(self.ui.scroll().max_offset().y);
                    let new_off = (old_off - (cur_y - target)).clamp(-max_off.max(0.), 0.);
                    want = Some((a, old_off, new_off));
                }
            }
            if let Some((a, old_off, new_off)) = want {
                *self.ui.reader_follow_mut() = Some(a);
                *self.ui.reader_follow_goal_mut() = if (new_off - old_off).abs() > 4. {
                    new_off
                } else {
                    0.
                };
                if (new_off - old_off).abs() > 4. {
                    self.ui
                        .scroll()
                        .set_offset(gpui::point(gpui::px(0.), gpui::px(new_off)));
                    cx.on_next_frame(window, |_this, _w, cx| cx.notify());
                }
            }
        }
        // 首帧虚拟化行高还没量全时，跟随目标可能落到 dock 后面（或窗口变化后旧目标
        // 不再适配）。只在当前句「刚露出底部安全区且没有完全滚出视口」时轻轻往上推，
        // 用户手动往上翻（当前句在视口下方之外）不被强行拉回。
        if poster
            && total > 0
            && vp_h > 100.
            && let Some(a) = active.filter(|a| *a < total)
        {
            let heights = vrows::Rows::new(self.ui.reader_page_rows());
            if heights.usable() && self.ui.reader_follow_goal().abs() <= 1. {
                let mut row_y = 0.;
                for i in 0..a {
                    row_y += heights.get(i);
                }
                let old_off = f32::from(self.ui.scroll().offset().y);
                let screen_y = col_top + row_y + old_off;
                let row_h = heights.get(a);
                let safe_bottom = f32::from(vb.bottom()) - dock_safe - 8.;
                let top = f32::from(vb.top());
                if screen_y + row_h > safe_bottom
                    && screen_y < f32::from(vb.bottom())
                    && screen_y >= top - 2.
                {
                    let max_off = f32::from(self.ui.scroll().max_offset().y);
                    let new_off =
                        (old_off + (follow_target() - screen_y)).clamp(-max_off.max(0.), 0.);
                    if (new_off - old_off).abs() > 4. {
                        *self.ui.reader_follow_goal_mut() = new_off;
                        self.ui
                            .scroll()
                            .set_offset(gpui::point(gpui::px(0.), gpui::px(new_off)));
                        cx.on_next_frame(window, |_this, _w, cx| cx.notify());
                    }
                }
            }
        }
        let (first, last, head_h, tail_h) = {
            let heights = vrows::Rows::new(self.ui.reader_page_rows());
            let known = heights.usable() && total > 0;
            // `bounds` 记的是**窗口坐标**（跟着滚动一起平移），所以直接和视口比：
            // 行的绘制 y = col_top + 行在列内的 y（同一坐标系，不掺滚动量）。
            let band = (
                f32::from(vb.top()) - col_top,
                f32::from(vb.bottom()) - col_top,
            );
            let mut f = 0usize;
            // 首帧 / 窗口刚变化（行高还没量到、虚拟化尚不可用）时只摆前屏这一段，
            // 不能退回全量（原因见 `vrows::INITIAL_ROWS`）。量到几行后下一帧进入正常虚拟化。
            let mut l = total;
            if !known || vp_h <= 40. {
                l = total.min(crate::player::vrows::INITIAL_ROWS);
            }
            if known && vp_h > 40. && spk_filter.is_none() {
                let (lo, hi) = (band.0 - PAD, band.1 + PAD);
                let (mut ff, mut ll) = (total, 0usize);
                let mut y = 0.;
                for i in 0..total {
                    let h = heights.get(i);
                    if y + h > lo && y < hi {
                        if i < ff {
                            ff = i;
                        }
                        ll = i + 1;
                    }
                    y += h;
                }
                // 视口滚到稿子外（过头/不够一屏）：给最近的一行，别摆空壳
                if ff >= ll {
                    ff = ff.min(total - 1);
                    ll = (ff + 1).min(total);
                }
                f = ff;
                l = ll;
            }
            // 不强制摆「当前句」：这页没有跟随滚动（整页 `#scroller` 归用户），当前句在
            // 视口外时本来也不可见；以前把远在几百行外的当前句也拉进来，白多摆 240 行
            // （实测构树 4.4ms → 只摆视口 ~0.5ms）。
            // 列自带的 py(18) 还在占位之外：head_h/tail_h 只算「没摆出来的那些行」的高度
            let mut head_h = 0.;
            let mut tail_h = 0.;
            for i in 0..f.min(total) {
                head_h += heights.get(i);
            }
            for i in l.min(total)..total {
                tail_h += heights.get(i);
            }
            if crate::probe::on("MYT_PROF") {
                let tab = self.ui.reader_page_rows();
                let hsum: f32 = tab.iter().sum();
                let hmax = tab.iter().copied().fold(0.0f32, f32::max);
                let sc_off = self.ui.scroll().offset();
                let sc_max = self.ui.scroll().max_offset();
                crate::log_debug!(
                    "reader",
                    "page total={} measured={} vp_h={:.0} vw={:.0} colw={:.0} off={:.0} sc=({:.0}/{:.0}) col={:.0} band=({:.0},{:.0}) rows=({},{}) new=({},{}) head={:.0} tail={:.0} hsum={:.0} hmax={:.0} h0={:.0}",
                    total,
                    heights.measured(),
                    vp_h,
                    width,
                    col_w,
                    off_y,
                    f32::from(sc_off.y),
                    f32::from(sc_max.y),
                    col_top,
                    band.0,
                    band.1,
                    prev_from,
                    prev_to,
                    f,
                    l,
                    head_h,
                    tail_h,
                    hsum,
                    hmax,
                    tab.first().copied().unwrap_or(0.),
                );
            }
            (f, l, head_h, tail_h)
        };
        // 按说话人筛选时走全量渲染（跳过的行会让虚拟化的子节点下标与实测行高错位），
        // 这时也不回填行高（span 记为 0），清掉筛选后的下一帧重新开始量。
        *self.ui.reader_page_span_mut() = if spk_filter.is_some() {
            (0, 0)
        } else {
            (first, last)
        };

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
                    .text_size(crate::ui::fs(9.))
                    .text_color(p.muted),
            );
            b
        };

        let mut top = div()
            .when(poster, |d| {
                d.h(px(56.))
                    .bg(crate::theme::tokens::fixed_rgba_08080ae6())
                    .border_color(crate::theme::tokens::fixed_rgba_ffffff0e())
            })
            .when(!poster, |d| d.h(px(44.)).border_color(p.line))
            .w_full()
            .flex()
            .items_center()
            .justify_between()
            .px(px(if poster { 16. } else { 10. }))
            .border_b_1()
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
                    .text_size(crate::ui::fs(10.5))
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
                    .text_size(crate::ui::fs(9.))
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
                                this.go(Page::Notes, cx);
                            })),
                    )
                    .when(self.library.intensive_collapsed(), |d| {
                        d.child(icon_btn("headphones", "精听四步").id("rd-sharp").on_click(
                            cx.listener(|this, _, _, cx| {
                                this.toggle_intensive(cx);
                            }),
                        ))
                    })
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
                            .text_size(crate::ui::fs(9.))
                            .text_color(if poster { p.accent } else { p.accent2 })
                            .child(ui::tracked("NOW PLAYING")),
                    ),
            );

        if self.prefs.subtitles_on() {
            top = top.child(div());
        }

        // 阅读面板的五根滑杆真正落到排版上
        let scale = self.prefs.reader_scale() / 100.;
        let en_size = if poster { 16. * scale } else { 21.5 * scale };
        let zh_size = if poster { 14. * scale } else { 17.5 * scale };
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
        // 顶部占位是第 0 个子节点（回填实测行高按下标对齐），行从 1 开始
        column = column.child(div().h(px(head_h)).flex_none());
        // 实时识别（真壳 `body.live-on`）：字幕页隐藏原文字稿，逐行显示本次识别的结果；
        // 新行到达时滚到底，停下后恢复静态文字稿（与真壳 `liveDisable` 一致）。
        let live_on = self.rt.live_on();
        if live_on {
            let lines: Vec<_> = self.rt.live_lines().to_vec();
            if lines.len() != self.ui.live_rows_seen() {
                *self.ui.live_rows_seen_mut() = lines.len();
                cx.on_next_frame(window, |this, _w, cx| {
                    let max = f32::from(this.ui.scroll().max_offset().y);
                    this.ui
                        .scroll()
                        .set_offset(gpui::point(gpui::px(0.), gpui::px(max)));
                    cx.notify();
                });
            }
            if self.rt.live_err() {
                let msg = self.rt.live_text().to_string();
                column = column.child(
                    div()
                        .w_full()
                        .mt(px(12.))
                        .text_size(crate::ui::fs(12.))
                        .line_height(crate::ui::fs(19.))
                        .text_color(gpui::Rgba {
                            r: 0.79,
                            g: 0.39,
                            b: 0.39,
                            a: 1.,
                        })
                        .child(msg),
                );
            }
            if lines.is_empty() {
                let msg = if self.rt.live_err() {
                    "本次会话没有识别出文字".to_string()
                } else {
                    "实时识别中…".to_string()
                };
                column = column.child(
                    div()
                        .w_full()
                        .py(px(40.))
                        .flex()
                        .flex_col()
                        .gap(px(6.))
                        .child(
                            div()
                                .text_size(crate::ui::fs(if poster { 15. } else { 16. }))
                                .text_color(p.muted)
                                .child(msg),
                        ),
                );
            } else {
                let n = lines.len();
                for (i, line) in lines.iter().enumerate() {
                    let is_active = i + 1 == n;
                    let stamp = clock(line.at);
                    let text = line.text.clone();
                    column = column.child(
                        div()
                            .id(("live-cue", i))
                            .relative()
                            .w_full()
                            .mx(px(-14.))
                            .px(px(14.))
                            .py(px(gap_y))
                            .rounded(if poster { px(0.) } else { p.r(8.) })
                            .when(poster && is_active, |d| {
                                d.bg(gpui::linear_gradient(
                                    90.,
                                    gpui::linear_color_stop(
                                        crate::theme::tokens::fixed_rgba_fd5c4721(),
                                        0.,
                                    ),
                                    gpui::linear_color_stop(
                                        crate::theme::tokens::fixed_rgba_fd5c4700(),
                                        0.64,
                                    ),
                                ))
                            })
                            .when(!poster && is_active, |d| d.bg(p.wash()))
                            .child(
                                div()
                                    .absolute()
                                    .left(px(0.))
                                    .top(px(16.))
                                    .bottom(px(16.))
                                    .w(px(2.))
                                    .rounded(p.r(2.))
                                    .bg(if is_active {
                                        if poster { p.accent } else { p.accent2 }
                                    } else {
                                        crate::theme::tokens::clear()
                                    }),
                            )
                            .child(
                                div()
                                    .flex()
                                    .items_start()
                                    .gap(px(12.))
                                    .child(
                                        div()
                                            .w(px(48.))
                                            .flex_none()
                                            .pt(px(if poster { 2. } else { 4. }))
                                            .text_size(crate::ui::fs(if poster {
                                                10.
                                            } else {
                                                11.
                                            }))
                                            .font_family("Consolas")
                                            .text_color(if is_active { p.accent } else { p.dim })
                                            .child(stamp),
                                    )
                                    .child(
                                        div()
                                            .flex_1()
                                            .min_w_0()
                                            .text_size(crate::ui::fs(en_size))
                                            .line_height(crate::ui::fs(lh_en))
                                            .font_weight(if is_active {
                                                gpui::FontWeight::SEMIBOLD
                                            } else {
                                                gpui::FontWeight::NORMAL
                                            })
                                            .text_color(if is_active { p.ink } else { p.muted })
                                            .child(text),
                                    ),
                            ),
                    );
                }
            }
        } else {
            // 没有文字稿：摆空态占位（正在加载字幕… / 这一集没有文字稿），别留一片空白
            if total == 0 {
                column = column.child(self.doc_placeholder(&ep, p, cx));
            }
            let find_hits = self.find_hits();
            let find_cur = find_hits.get(self.ui.find_at()).copied();
            let cues = self.cues_ref();
            for (i, c) in cues
                .iter()
                .enumerate()
                .skip(first)
                .take(last.saturating_sub(first))
            {
                let is_active = Some(i) == active;
                if let Some(f) = spk_filter
                    && c.speaker != Some(f)
                {
                    continue;
                }
                let start = c.t as f32;
                let stamp = clock(start);
                let spk = self.speaker_label_of(c.speaker);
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
                let wstate = words::Words::new(words, self.library.elapsed(), frac)
                    .with_reduced(crate::motion::reduced_motion());
                let idx = if is_active && self.prefs.word_mode() {
                    wstate.index()
                } else {
                    None
                };
                let seek_to = words::seek_target_for_line(
                    start as f64,
                    self.rt.audio().shared.pos(),
                    self.library.elapsed() as f64,
                    duration as f64,
                )
                .map(|v| v as f32)
                .unwrap_or(start);
                column = column.child(
                    div()
                        .id(format!("cue-{}", i))
                        .relative()
                        .when(self.ui.intensive_blind(), |d| d.opacity(0.16))
                        .mx(px(-14.))
                        .px(px(14.))
                        .py(px(gap_y))
                        .rounded(if poster { px(0.) } else { p.r(8.) })
                        .when(poster, |el| {
                            el.when(is_active, |d| {
                                d.bg(gpui::linear_gradient(
                                    90.,
                                    gpui::linear_color_stop(
                                        crate::theme::tokens::fixed_rgba_fd5c4721(),
                                        0.,
                                    ),
                                    gpui::linear_color_stop(
                                        crate::theme::tokens::fixed_rgba_fd5c4700(),
                                        0.64,
                                    ),
                                ))
                            })
                        })
                        .when(!poster && is_active, |el| el.bg(p.wash()))
                        .when(find_cur == Some(i), |el| {
                            el.bg(crate::app::find::find_cur_bg(p))
                        })
                        .when(find_cur != Some(i) && find_hits.contains(&i), |el| {
                            el.bg(crate::app::find::find_hit_bg(p))
                        })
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
                                    if poster { p.accent } else { p.accent2 }
                                } else {
                                    crate::theme::tokens::clear()
                                }),
                        )
                        // 真壳 `.cue.find-cur{box-shadow:inset 2px 0 0 accent2}`：查找当前命中的整行左缘标线
                        .when(find_cur == Some(i), |d| {
                            d.child(
                                div()
                                    .absolute()
                                    .left(px(0.))
                                    .top_0()
                                    .bottom_0()
                                    .w(px(2.))
                                    .bg(p.status()),
                            )
                        })
                        .child(
                            div()
                                .flex()
                                .gap(px(12.))
                                .child(
                                    div()
                                        .w(px(54.))
                                        .flex_shrink_0()
                                        .flex_col()
                                        .pt(px(7.))
                                        .text_size(crate::ui::fs(9.5))
                                        .text_color(if is_active {
                                            if poster { p.accent } else { p.accent2 }
                                        } else {
                                            p.muted
                                        })
                                        .child(stamp.to_string())
                                        .when_some(spk, |d, nm| {
                                            d.child(
                                                div()
                                                    .font_family("Segoe UI")
                                                    .text_size(crate::ui::fs(8.5))
                                                    .text_color(p.dim)
                                                    .child(nm),
                                            )
                                        }),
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
                                                .text_size(crate::ui::fs(en_size))
                                                .line_height(crate::ui::fs(lh_en))
                                                .children(words.iter().enumerate().map(
                                                    |(wi, w)| {
                                                        // 真壳 `.word` 三态：已读满亮 / 当前词高亮带 / 未读按 `--pending-op` 压暗
                                                        let cur = Some(wi) == idx;
                                                        let level = if is_active {
                                                            wstate.level(wi)
                                                        } else {
                                                            1.
                                                        };
                                                        // 逐词查词：真壳单词 span 上 stopPropagation 后 lookupWord(raw, at)，
                                                        // 所以点词只开词面板、不 seek 整句（句子的 on_click 收不到这次 up）
                                                        let raw = w.text.clone();
                                                        let at = start as f64;
                                                        // 生词本三态（真壳 .word.study-learning/-known/-ignored）：
                                                        // 琥珀/绿下划线画在词上，忽略态整体再暗一档
                                                        let st =
                                                            self.library.study().status_of(&raw);
                                                        let base_op = if is_active {
                                                            pending + (1. - pending) * level
                                                        } else {
                                                            1.
                                                        };
                                                        super::wordpanel::word_term_mark(
                                                    div()
                                                        .id(("rd-w", (i << 16) | wi))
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
                                                                // 真壳海报墙 `.word.on`：无下划线，纯白字 +
                                                                // text-shadow: 0 0 18px rgba(253,92,71,.55)。
                                                                // GPUI 没有 text-shadow / blur，用四向低透明珊瑚字副本
                                                                // 叠在正文字下面近似柔光晕（不做 2px 下划线）。
                                                                .when(poster && cur, |d| {
                                                                    let halo =
                                                                        |dx: f32, dy: f32| {
                                                                            div()
                                                                                .absolute()
                                                                                .left(px(dx))
                                                                                .top(px(dy))
                                                                                .whitespace_nowrap()
                                                                                .text_color(
                                                                                    crate::theme::tokens::fixed_rgba_fd5c4766(),
                                                                                )
                                                                                .child(
                                                                                    w.text.clone(),
                                                                                )
                                                                        };
                                                                    d.child(halo(-1.5, 0.))
                                                                        .child(halo(1.5, 0.))
                                                                        .child(halo(0., -1.5))
                                                                        .child(halo(0., 1.5))
                                                                })
                                                                .child(w.text.clone())
                                                                // 非海报墙保留逐词实心高亮带；海报墙按真壳只留光晕
                                                                .when(cur && !poster, |d| {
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
                                                    },
                                                )),
                                        )
                                        .child(
                                            div()
                                                .mt(px(2.))
                                                .text_size(crate::ui::fs(zh_size))
                                                .line_height(crate::ui::fs(lh_zh))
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

            // 尾部占位：没摆出来的下半截用实测行高撑住，滚动行程才对得上
            if tail_h > 0. {
                column = column.child(div().h(px(tail_h)).flex_none());
            }
        }

        // 沉浸阅读（真壳 `body.immersive`）：藏掉阅读顶栏动作，底部留白收窄（dock 也藏了）
        let immersive = self.ui.immersive();
        // 海报墙主题：精听四步是固定悬浮层（见 render.rs 的 intensive_float_layer），
        // 不在滚动流里占位；这里只给正文顶部留出恰好不被浮层压住的空白。
        let intensive_float = poster && self.intensive_float_visible();
        let pad_top = if intensive_float {
            crate::player::intensive::INTENSIVE_FLOAT_TOP
                + self.intensive_panel_h()
                + crate::player::intensive::INTENSIVE_FLOAT_GAP
        } else {
            // 海报墙顶栏是 fixed 覆盖层（top 15 + 高 56），正文顶部必须从顶栏下缘再往下留白：
            // 原先照搬 48px，首行落在按钮下沿的渐变区里，滚动时正文透到按钮后面（窄窗实拍）。
            crate::app::chrome_poster::READER_TOP_BOTTOM + 10.
        };
        let mut page = div()
            .flex()
            .flex_col()
            .w_full()
            // 海报墙阅读页顶栏是 fixed 覆盖层（poster_reader_top），正文按真壳
            // `.transcript` 的 padding-top:48px 留白，不再在流内塞一条 56px 顶栏。
            .when(poster, |d| d.pt(px(pad_top)))
            // 底部控制条 56px + 呼吸空间，别让最后一句压在条子下面
            .pb(px(if immersive { 24. } else { 184. }));
        if !immersive && !poster {
            page = page.child(top);
        }
        let bar_w = self.prefs.reader_w();
        // 海报墙以外的主题维持真壳内联流式布局；海报墙交给根层悬浮。
        if !poster && let Some(bar) = self.intensive_bar(p, bar_w, cx) {
            page = page.child(
                div()
                    .w_full()
                    .flex()
                    .justify_center()
                    .px(px(22.))
                    .child(bar),
            );
        }
        if let Some(sb) = self.speaker_bar(p, cx) {
            page = page.child(sb);
        }
        page.child(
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
                        .text_size(crate::ui::fs(10.5))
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
            .bg(p.overlay_bg())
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
                    .text_size(crate::ui::fs(12.))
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
                    .flex_none()
                    .mr(px(4.))
                    .child(self.volume_inline(p, cx, "rb-vol", 88., false)),
            )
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
