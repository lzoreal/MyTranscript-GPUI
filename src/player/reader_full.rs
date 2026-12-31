//! 播放器覆盖层、底部浮层、单集页。
use crate::app::{AppState, Sheet};
use crate::data::clock;
use crate::icons;
use crate::layout::{READER_COMFY, READER_FOLLOW_AT};
use crate::pages::MONO;
use crate::player::*;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Context, Div, Window, div, linear_color_stop, linear_gradient, px};
impl AppState {
    /// 播控台的播放页（真壳 `body.player-open` 那一屏）：
    /// 44 顶部条（← 主页 / 剧集 笔记 精听 / ⓘ 窗钮）→ 760 宽逐句稿 → 95 贴底 dock。
    /// 实测量测（1067×700）：顶部条 y62..106，正文列 x153.5..913.5、pt60，
    /// cue 为 `padding 16 0 16 26`、时间码 11px 在左 65 列、英文 16/30，dock 95（时间轴 40 + 主体 55）。
    pub fn reader_full(&mut self, p: &Palette, window: &mut Window, cx: &mut Context<Self>) -> Div {
        let Some(ep) = self.current_episode().cloned() else {
            return self.reader_empty_state(p, cx);
        };
        if let Some(sk) = p.skeleton
            && sk.transcript != mt_core::theme::TranscriptArchetype::Flow
        {
            return self.reader_arch_transcript(p, window, &ep, sk.transcript, cx);
        }
        let duration = ep.seconds.max(1) as f32;
        // 正文标记（真壳 `studyApplyWordMarks`）：术语表只取一次，逐句做 1–6 词窗口匹配。
        let terms = self.study_term_map();
        let t = self.library.elapsed();
        // 当前句：借用稿子算下标。以前这里把 907 句连词表整份克隆成 CueRow，
        // 每帧十万字节级分配 + 万次 String clone，是构树耗时的大头之一。
        let active = {
            let cues = self.cues_ref();
            let at = cues.iter().rposition(|c| c.t as f32 <= t);
            // 读完了就不再算「当前句」（真壳 `locateCue`：`t > speechEnd + 0.35` 返回 -1）。
            // 少了这一条，播到稿子末尾之后最后一句会一直亮着，下划线也就永远停在那儿。
            at.filter(|&i| {
                let c = &cues[i];
                let next = cues.get(i + 1).map(|c| c.t as f32);
                t <= words::speech_end(&c.words, c.t as f32, next, duration) + 0.35
            })
        };
        // ---- 视口虚拟化 ----
        // 907 句 × 十几个词 = 一万多个节点，全量摆出来一帧光排版就五十多毫秒。
        // 这里只摆视口（上下各留一大截余量）里的行，上下用**实测行高**做等高占位：
        // 滚动行程、跟随滚动、点击命中都与全量渲染一致，没摆出来的本来也不在屏幕上。
        // 先只借一下句数：下面要动 ui 里的行高表，长借会把 &mut 挡死
        let total = self.cues_ref().len();
        // ---- 正文排版（真壳 console 覆盖） ----
        // `html[data-theme="console"] .transcript .cue`：sans 16px / line-height 1.95 /
        // 颜色 soft，活动句 ink；`body.player-open .cue`：padding 16 竖向、底边一条 accent 8% 的线。
        let console_skin = p.kind == crate::theme::Kind::Console;
        let cue_scale = self.prefs.reader_scale() / 100.;
        let cue_size = if console_skin { 16. } else { 18.5 } * cue_scale;
        let cue_lh = cue_size
            * if console_skin {
                1.95
            } else {
                self.prefs.reader_lh()
            };
        // active 词高亮带：`.word.active` 的 background-image 罩住行盒下半截（56%~95%）。
        let band_top = 3. + cue_lh * 0.56;
        let band_h = cue_lh * 0.39;
        let vp = self.ui.reader_scroll().bounds();
        let off_y: f32 = (-self.ui.reader_scroll().offset().y).into();
        let vp_h: f32 = vp.size.height.into();
        // 行高表：换集或改宽度（折行会变）就作废重来。
        // 宽度在首帧还是 0（滚动容器没量过），这时**不能**把键写死成 `@0`，
        // 否则第二帧键变成真实宽度、又被判成「换了表」，行高就永远量不出来、虚拟化永不生效。
        let width: f32 = vp.size.width.into();
        let key = format!("{}@{:.0}", ep.id, width);
        let key_set = !self.ui.reader_rows_for().is_empty();
        if self.ui.reader_rows().len() != total
            || (width > 1. && key_set && self.ui.reader_rows_for() != &key)
        {
            *self.ui.reader_rows_mut() = vec![0.; total];
            *self.ui.reader_rows_span_mut() = (0, 0);
        }
        if width > 1. {
            *self.ui.reader_rows_for_mut() = key;
        }
        // 上一帧摆出来的行，这一帧读得到它们的实测几何：回填行高
        let (prev_from, prev_to) = self.ui.reader_rows_span();
        if prev_to > prev_from {
            let mut got: Vec<(usize, f32)> = Vec::with_capacity(prev_to - prev_from);
            for i in prev_from..prev_to {
                if let Some(b) = self.ui.reader_scroll().bounds_for_item(i - prev_from + 1) {
                    let h: f32 = b.size.height.into();
                    if h > 1. {
                        got.push((i, h));
                    }
                }
            }
            let rows = self.ui.reader_rows_mut();
            for (i, h) in got {
                if let Some(slot) = rows.get_mut(i) {
                    *slot = h;
                }
            }
        }
        // 视口覆盖的行区间；行高只用中位数估（还没量到的行），量到的行逐步校正。
        // 这一段把行高表用完就丢：下面要动 `ui` 的字段，长借会把 `&mut` 挡死。
        let (first, last, head_h, tail_h) = {
            let heights = vrows::Rows::new(self.ui.reader_rows());
            let known = heights.usable();
            if crate::probe::on("MYT_PROF") {
                crate::log_debug!(
                    "reader",
                    "full total={} measured={} vp_h={:.0} off={:.0} span=({},{})",
                    total,
                    heights.measured(),
                    vp_h,
                    off_y,
                    prev_from,
                    prev_to
                );
            }
            let (mut first, mut last) = (0usize, total);
            if !(known && vp_h > 40.) {
                // 首帧 / 刚换宽度：行高还没量到，先只摆前屏 `INITIAL_ROWS` 句。
                // 量到几行后下一帧就按中位数估值进入正常视口虚拟化（见 vrows 模块注释）。
                last = total.min(vrows::INITIAL_ROWS);
            }
            if known && vp_h > 40. {
                const PAD: f32 = 480.;
                let (lo, hi) = (off_y, off_y + vp_h + PAD);
                let (mut f, mut l) = (total, 0usize);
                let mut y = 68.;
                for i in 0..total {
                    let h = heights.get(i);
                    if y + h > lo && y < hi {
                        if i < f {
                            f = i;
                        }
                        l = i + 1;
                    }
                    y += h;
                }
                // 视口滚到稿子外面（过头/不到头）：给最近的一行，别把空壳摆上去
                if f >= l {
                    f = f.min(total - 1);
                    l = (f + 1).min(total);
                }
                first = f;
                last = l;
            }
            // 当前句必须摆出来：跟随滚动要拿它的实测几何
            if let Some(a) = active {
                first = first.min(a.saturating_sub(3));
                last = last.max((a + 4).min(total));
            }
            let mut head_h = 68.;
            let mut tail_h = 0.;
            for i in 0..first.min(total) {
                head_h += heights.get(i);
            }
            for i in last.min(total)..total {
                tail_h += heights.get(i);
            }
            (first, last, head_h, tail_h)
        };
        *self.ui.reader_rows_span_mut() = (first, last);

        // 跟随滚动：当前句变了才认一次，别每帧抢用户的手动滚动（真壳 `scrollCue` 的 edge 模式）
        if self.ui.reader_cue() != active {
            *self.ui.reader_cue_mut() = active;
            // 换句时排一个「待摆正」：本帧先最小滚动兜底（首帧行几何还没量），下一帧量到了再落位
            *self.ui.reader_anchor_mut() = active;
        }
        // 当前句被用户滚出视野时，显示「回到当前句」浮动药丸（真壳 `#jumpPill.on`）。
        let mut jump_away = false;
        if let Some(a) = active.filter(|a| self.ui.reader_anchor() == Some(*a)) {
            let boxr = self.ui.reader_scroll().bounds();
            let h = boxr.size.height;
            let mut off = self.ui.reader_scroll().offset();
            // 第 0 个子节点是顶部留白占位，行从 1 开始；虚拟化后还要减掉上一帧的起始行
            let ix = a.saturating_sub(prev_from) + 1;
            // 这句这一帧真摆出来了就用实测几何；没摆出来（刚跳进来 / 刚换句）就按
            // 行高表算它的内容 y。**不能再退回 `scroll_to_item`**：虚拟化之后
            // 「第几个子节点」不再是「第几句」，那样会把页面甩到毫不相干的位置。
            let (row_top, precise): (gpui::Pixels, bool) =
                match self.ui.reader_scroll().bounds_for_item(ix) {
                    Some(row) => (row.top(), true),
                    None => {
                        let hs = vrows::Rows::new(self.ui.reader_rows());
                        let mut y = 68.;
                        for i in 0..a {
                            y += hs.get(i);
                        }
                        (px(y), hs.usable())
                    }
                };
            if crate::probe::on("MYT_PROF") {
                crate::log_debug!(
                    "foll",
                    "a={} ix={} from={} top={:.0} off={:.0} precise={}",
                    a,
                    ix,
                    prev_from,
                    f32::from(row_top),
                    f32::from(off.y),
                    precise
                );
            }
            // 真壳 `scrollCue` 桌面档是 edge：只有当前句快跑出舒适带才动，
            // 否则每换一句都把句子拽回同一高度，读起来是「整页在抽搐」。
            // 屏幕 y = 容器 top + offset.y + 行 top
            let screen_top = boxr.top() + off.y + row_top;
            let comfy = screen_top >= boxr.top() + h * READER_COMFY.0
                && screen_top <= boxr.top() + h * READER_COMFY.1;
            if !comfy {
                // 参考帧里当前句在视口 38% 高度（中偏上），视线不用上下追
                off.y = boxr.top() + h * READER_FOLLOW_AT - row_top;
                // `max_offset()` 给的是可滚动的正幅值，真实下界是它的负数。
                // 布局还没量出来时它是 0：这时候**不能**按 0 收口（会把页面钉在顶部，
                // 深位置跳进来就再也滚不下去），直接把算好的内容偏移交出去。
                let floor = -self.ui.reader_scroll().max_offset().y;
                if floor < px(-1.) {
                    off.y = off.y.clamp(floor, px(0.));
                }
                self.ui.reader_scroll().set_offset(off);
            }
            let cur_top = boxr.top() + off.y + row_top;
            jump_away = cur_top < boxr.top() - px(4.) || cur_top > boxr.top() + h - px(24.);
            // 只有「用实测几何」落位成功才算完。首帧行高还全是估值（换集 / 换窗口尺寸），
            // 这时候落位会差出几十行 —— 留着 anchor，下一帧量到真实行高再落一次。
            if precise {
                *self.ui.reader_anchor_mut() = None;
            }
        } else if let Some(a) = active {
            // 没在「待摆正」状态：用户自己滚走了，按当前实测几何判断当前句是否还在视野里。
            let boxr = self.ui.reader_scroll().bounds();
            let h = boxr.size.height;
            if let Some(row) = self
                .ui
                .reader_scroll()
                .bounds_for_item(a.saturating_sub(prev_from) + 1)
            {
                let off = self.ui.reader_scroll().offset();
                let cur_top = boxr.top() + off.y + row.top();
                jump_away = cur_top < boxr.top() - px(4.) || cur_top > boxr.top() + h - px(24.);
            }
        }

        let top = self.reader_full_top(p, window, cx);
        // ---- 逐句稿 ----
        // 滚动容器**自己**装 cue 行（不再套一层 column）：`scroll_to_item(i)` 按「滚动容器的第 i 个
        // 直接子节点」定位，所以顶部留白算第 0 个、cue 从 1 开始，跟随滚动才落得准。
        let mut column = div()
            .id("rdx-scroll")
            .flex_1()
            .min_h_0()
            .overflow_y_scroll()
            .track_scroll(self.ui.reader_scroll())
            .flex()
            .flex_col()
            .items_center();
        column = column.child(div().h(px(head_h)).flex_none());
        // 实时识别开启时隐藏原文字稿，逐行显示本次识别结果并自动跟随到底（真壳 `.live-on`）。
        let live_on = self.rt.live_on();
        if live_on {
            let lines: Vec<_> = self.rt.live_lines().to_vec();
            if lines.len() != self.ui.live_rows_seen() {
                *self.ui.live_rows_seen_mut() = lines.len();
                cx.on_next_frame(window, |this, _w, cx| {
                    let max = f32::from(this.ui.reader_scroll().max_offset().y);
                    this.ui
                        .reader_scroll()
                        .set_offset(gpui::point(gpui::px(0.), gpui::px(max)));
                    cx.notify();
                });
            }
            if self.rt.live_err() {
                let msg = self.rt.live_text().to_string();
                column = column.child(
                    div()
                        .w_full()
                        .max_w(px(760.))
                        .mt(px(14.))
                        .pl(px(26.))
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
                        .max_w(px(760.))
                        .py(px(32.))
                        .pl(px(26.))
                        .flex()
                        .flex_col()
                        .gap(px(6.))
                        .child(
                            div()
                                .text_size(crate::ui::fs(cue_size))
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
                            .id(("rdx-live", i))
                            .relative()
                            .w_full()
                            .max_w(px(760.))
                            .flex_none()
                            .flex()
                            .py(px(16.))
                            .pl(px(26.))
                            .font_family(if console_skin { "Segoe UI" } else { p.font() })
                            .text_size(crate::ui::fs(cue_size))
                            .line_height(crate::ui::fs(cue_lh))
                            .border_b_1()
                            .border_color(p.accent.opacity(0.08))
                            .child(
                                div()
                                    .absolute()
                                    .left(px(-14.))
                                    .top(px(19.))
                                    .bottom(px(19.))
                                    .w(px(2.))
                                    .when(is_active, |d| {
                                        d.bg(linear_gradient(
                                            180.,
                                            linear_color_stop(p.status().opacity(0.85), 0.),
                                            linear_color_stop(p.accent.opacity(0.19), 1.),
                                        ))
                                    }),
                            )
                            .child(
                                div()
                                    .w(px(65.))
                                    .flex_none()
                                    .pt(px(5.))
                                    .font_family("Consolas")
                                    .text_size(crate::ui::fs(11.))
                                    .line_height(crate::ui::fs(15.4))
                                    .text_color(if is_active { p.status() } else { p.dim })
                                    .child(stamp),
                            )
                            .child(
                                div()
                                    .flex_1()
                                    .min_w_0()
                                    .font_weight(if is_active {
                                        gpui::FontWeight::SEMIBOLD
                                    } else {
                                        gpui::FontWeight::NORMAL
                                    })
                                    .text_color(if is_active { p.ink } else { p.soft })
                                    .child(text),
                            ),
                    );
                }
            }
        } else {
            if total == 0 {
                column = column.child(self.doc_placeholder(&ep, p, cx));
            }
            let find_hits = self.find_hits();
            let find_cur = find_hits.get(self.ui.find_at()).copied();
            let cues = self.cues_ref();
            let word_mode = self.prefs.word_mode();
            let pending = self.prefs.reader_pending() / 100.;
            // 旧筛选只认当前稿子里真实存在的说话人，避免换集后把整页压暗
            let spk_filter: Option<u16> = self
                .ui
                .speaker_filter()
                .filter(|id| cues.iter().any(|c| c.speaker == Some(*id)));
            for (i, c) in cues
                .iter()
                .enumerate()
                .skip(first)
                .take(last.saturating_sub(first))
            {
                let is_active = Some(i) == active;
                let spk = self.speaker_label_of(c.speaker);
                let spk_dim = spk_filter.is_some_and(|f| c.speaker != Some(f));
                let start = c.t as f32;
                let stamp = clock(start);
                // 没有词级时间戳时按空格切（真壳同样兜底），借一个局部向量，不 clone 整集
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
                // 术语匹配只在真有术语表时做：术语表空着时逐句过一万词纯属白烧
                let marks = if terms.is_empty() {
                    Vec::new()
                } else {
                    let plain: Vec<String> = words.iter().map(|w| w.text.clone()).collect();
                    mt_core::study_ai::match_terms(&plain, &terms)
                };
                // 句内进度：当前句从自己起点推进到下一句起点；非当前句给 0（不参与逐词）
                let frac = if is_active {
                    let next = cues.get(i + 1).map(|c| c.t as f32).unwrap_or(duration);
                    ((t - start) / (next - start).max(1.)).clamp(0., 1.)
                } else {
                    0.
                };
                let wstate =
                    words::Words::new(words, t, frac).with_reduced(crate::motion::reduced_motion());
                // 逐句模式（设置里关掉逐词）：整句点亮、不画词级下划线
                let idx = if is_active && word_mode {
                    wstate.index()
                } else {
                    None
                };
                // MYT_PROF：逐词同步探针 —— 当前句 / 当前词 / 该词的起点，用来核对「高亮跟不跟得上音频」
                if is_active && crate::probe::on("MYT_PROF") {
                    let lag = idx
                        .and_then(|k| words.get(k).map(|w| t - w.s as f32))
                        .unwrap_or(-1.);
                    crate::log_debug!(
                        "word",
                        "t={:.2} cue={} n_words={} idx={} lag={:.0}ms timed={}",
                        t,
                        i,
                        words.len(),
                        idx.map(|k| k as i64).unwrap_or(-1),
                        lag * 1000.,
                        wstate.timed()
                    );
                }
                let seek_to = words::seek_target_for_line(
                    start as f64,
                    self.rt.audio().shared.pos(),
                    t as f64,
                    duration as f64,
                )
                .map(|v| v as f32)
                .unwrap_or(start);
                column = column.child(
                    div()
                        .id(("rdx-cue", i))
                        .relative()
                        .when(self.ui.intensive_blind(), |d| d.opacity(0.16))
                        .when(spk_dim, |d| d.opacity(0.22))
                        .w_full()
                        .max_w(px(760.))
                        .flex_none()
                        .when(find_cur == Some(i), |d| {
                            d.bg(crate::app::find::find_cur_bg(p))
                        })
                        .when(find_cur != Some(i) && find_hits.contains(&i), |d| {
                            d.bg(crate::app::find::find_hit_bg(p))
                        })
                        // 真壳 `.cue.find-cur{box-shadow:inset 2px 0 0 accent2}`：左侧 2px 标线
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
                        .flex()
                        .py(px(16.))
                        .pl(px(26.))
                        .font_family(if console_skin { "Segoe UI" } else { p.font() })
                        .text_size(crate::ui::fs(cue_size))
                        .line_height(crate::ui::fs(cue_lh))
                        .border_b_1()
                        .border_color(p.accent.opacity(0.08))
                        .cursor_pointer()
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.set_elapsed(seek_to);
                            this.set_playing(true);
                            cx.notify();
                        }))
                        .child(
                            // 真壳 `.cue::before`：左侧 2px 渐变竖条；`body.player-open` 下
                            // left -14 / top 19 / bottom 19，从 accent2 渐变到 accent 22%。
                            div()
                                .absolute()
                                .left(px(-14.))
                                .top(px(19.))
                                .bottom(px(19.))
                                .w(px(2.))
                                .when(is_active, |d| {
                                    d.bg(linear_gradient(
                                        180.,
                                        linear_color_stop(p.status().opacity(0.85), 0.),
                                        linear_color_stop(p.accent.opacity(0.19), 1.),
                                    ))
                                }),
                        )
                        .child(
                            div()
                                .w(px(65.))
                                .flex_none()
                                .flex_col()
                                .pt(px(5.))
                                .font_family("Consolas")
                                .text_size(crate::ui::fs(11.))
                                .line_height(crate::ui::fs(15.4))
                                // 真壳 `.cue.active .stamp{color:var(--accent2)}`
                                .text_color(if is_active { p.status() } else { p.dim })
                                .child(stamp)
                                .when_some(spk, |d, nm| {
                                    d.child(
                                        div()
                                            .font_family("Segoe UI")
                                            .line_height(crate::ui::fs(12.))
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
                                .child(div().flex().flex_wrap().flex_1().min_w_0().children(
                                    words.iter().enumerate().map(|(wi, w)| {
                                        // 真壳 `.word` 三态：已读满亮 / 当前词带高亮带 / 未读降不透明度，
                                        // 换词时 160ms 线性过渡（`words::Words` 出帧系数，这里插值）
                                        let on = Some(wi) == idx;
                                        let level = if is_active { wstate.level(wi) } else { 1. };
                                        let alpha = if is_active {
                                            pending + (1. - pending) * level
                                        } else {
                                            1.
                                        };
                                        // 点词查词（真壳长按/选中 → lookupWord(raw, at)）：
                                        // 词的起点时间戳一起传，面板里给「本词 12:45」胶囊
                                        let text = w.text.clone();
                                        let at = w.s;
                                        // 生词本三态 + 术语表记号（真壳 `.word.study-*` / `.word.vocab-mark`）
                                        let st = self.library.study().status_of(&w.text);
                                        // 一个词只出一个 div：词间距/上下留白/相对定位全挂在它身上。
                                        // 早年是「外层 pr(4) + 内层 relative py(3)」两个 div，一万词就是
                                        // 两万个节点，一帧光排版就几十毫秒。
                                        // 真壳 `.word.active` 高亮带是罩住行盒下半截的实心色块（56%~95%），
                                        // 必须画在文字**前面**（先入子节点=在下层），否则会盖住字形。
                                        let mut wd = div()
                                            .id(("rdx-w", (i << 16) | wi))
                                            .relative()
                                            .pr(px(4.))
                                            .py(px(3.))
                                            .cursor_pointer()
                                            .text_color(if on {
                                                p.bright
                                            } else if is_active {
                                                p.ink
                                            } else {
                                                p.soft
                                            });
                                        if on {
                                            wd = wd.child(
                                                div()
                                                    .absolute()
                                                    .left(px(0.))
                                                    .right(px(4.))
                                                    .top(px(band_top))
                                                    .h(px(band_h))
                                                    .bg(p.word_band()),
                                            );
                                        }
                                        wd = wd.child(w.text.clone());
                                        super::wordpanel::word_term_mark(
                                            wd,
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
                                    }),
                                ))
                                .when(
                                    self.prefs.bilingual()
                                        && !c.zh.as_deref().unwrap_or("").is_empty(),
                                    |d| {
                                        d.child(
                                            div()
                                                .mt(px(2.))
                                                .font_family("Microsoft YaHei")
                                                .text_size(crate::ui::fs(14.))
                                                .line_height(crate::ui::fs(24.))
                                                .text_color(if is_active { p.soft } else { p.dim })
                                                .child(c.zh.clone().unwrap_or_default()),
                                        )
                                    },
                                ),
                        ),
                );
            }
            // 尾部占位：没摆出来的下半截用实测行高撑住，滚动行程才对得上
            if tail_h > 0. {
                column = column.child(div().h(px(tail_h)).flex_none());
            }
        }

        // ---- 贴底 95 dock：时间轴 40 + 主体 55 ----
        let frac = (self.library.elapsed() / duration).clamp(0., 1.);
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
                .child(
                    self.rt
                        .motion()
                        .hover_wash(id, gpui::Hsla::from(p.wash()), p.r(6.)),
                )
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
                .border_color(self.rt.motion().hover_color(
                    &key,
                    if on { p.accent.opacity(0.52) } else { p.line2 },
                    p.accent_ink,
                ))
                .when(on, |d| d.bg(p.accent.opacity(0.07)))
                .text_size(crate::ui::fs(11.))
                .font_family(MONO)
                .text_color(if on { p.accent } else { p.soft })
                .cursor_pointer()
                .relative()
                .child(label)
                .child(self.rt.motion().hover_probe(key.clone(), key))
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
                            .text_size(crate::ui::fs(11.))
                            .text_color(p.soft)
                            .child(clock(self.library.elapsed())),
                    )
                    .child(
                        // 时间轴：真壳这里是 `<input type=range id=seek>`，可点可拖。
                        // 命中区做成整条 22px 高（视觉线还是 2px，居中），
                        // 横坐标由 `seek_track` 的实测几何换算成 0..1。
                        div()
                            .id("rdk-seek")
                            .relative()
                            .tooltip(ui::tip(
                                "点击或拖动跳转进度（波形竖条=响度 · 竖线=章节 · 黄段=广告）",
                            ))
                            .flex_1()
                            .h(px(22.))
                            .flex()
                            .items_center()
                            .cursor_pointer()
                            .track_scroll(self.ui.seek_track())
                            .on_mouse_down(
                                gpui::MouseButton::Left,
                                cx.listener(|this, ev: &gpui::MouseDownEvent, _, cx| {
                                    let b = this.ui.seek_track().bounds();
                                    let bw = f32::from(b.size.width);
                                    if bw >= 1. {
                                        let f = ((f32::from(ev.position.x)
                                            - f32::from(b.origin.x))
                                            / bw)
                                            .clamp(0., 1.);
                                        *this.ui.seek_hover_mut() = Some(f);
                                    }
                                    this.scrub_from_x(f32::from(ev.position.x));
                                    cx.notify();
                                }),
                            )
                            .on_mouse_move(cx.listener(|this, ev: &gpui::MouseMoveEvent, _, cx| {
                                // 悬停就把鼠标位置换成分数，画上面的时间气泡
                                let b = this.ui.seek_track().bounds();
                                let bw = f32::from(b.size.width);
                                let hf = (bw >= 1.).then(|| {
                                    ((f32::from(ev.position.x) - f32::from(b.origin.x)) / bw)
                                        .clamp(0., 1.)
                                });
                                if hf.is_some() && this.ui.seek_hover() != hf {
                                    *this.ui.seek_hover_mut() = hf;
                                    cx.notify();
                                }
                                if ev.pressed_button == Some(gpui::MouseButton::Left) {
                                    this.scrub_from_x(f32::from(ev.position.x));
                                    cx.notify();
                                }
                            }))
                            .on_hover(cx.listener(|this, on: &bool, _, cx| {
                                // 拖动中即使指针划出进度条，也保留气泡跟随（松手后移出再清）。
                                if !on && !this.ui.scrubbing() && this.ui.seek_hover().is_some() {
                                    *this.ui.seek_hover_mut() = None;
                                    cx.notify();
                                }
                            }))
                            .on_mouse_up(
                                gpui::MouseButton::Left,
                                cx.listener(|this, _, _, cx| {
                                    this.scrub_end();
                                    cx.notify();
                                }),
                            )
                            .child({
                                // 波形进度条：解码过的段落画峰值竖条 + 章节刻度 + 广告警示段；
                                // 没解出波形时退回原来的细线进度条。
                                let wave = self.rt.audio().wave();
                                let dur_s = duration.max(0.1);
                                if wave.len() >= 2 && dur_s > 0. {
                                    let chs: Vec<f32> =
                                        self.chapters().iter().map(|(t, _)| *t).collect();
                                    let ads: Vec<(f32, f32)> =
                                        self.ad_ranges().iter().map(|r| (r.start, r.end)).collect();
                                    ui::wave_bar(ui::WaveBar {
                                        wave,
                                        duration: dur_s,
                                        cur: self.library.elapsed(),
                                        chapters: &chs,
                                        ads: &ads,
                                        played: p.accent.into(),
                                        idle: p.line2.into(),
                                        chapter: p.muted.opacity(0.55).into(),
                                        ad: crate::theme::tokens::fixed_rgba_f5c04ed9().into(),
                                        height: 20.,
                                    })
                                    .into_any_element()
                                } else {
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
                                        )
                                        // 拖动中的手柄：真壳那个 range 的圆形把手
                                        .when(self.ui.scrubbing(), |d| {
                                            d.child(
                                                div()
                                                    .absolute()
                                                    .top(px(-4.))
                                                    .left(gpui::relative(frac))
                                                    .ml(px(-5.))
                                                    .size(px(10.))
                                                    .rounded(px(5.))
                                                    .bg(p.accent),
                                            )
                                        })
                                        .into_any_element()
                                }
                            })
                            // 悬停时间气泡：跟着鼠标位置显示时间；落在广告段里用广告色并标「广告」
                            .children(self.ui.seek_hover().map(|hf| {
                                let at = hf * duration;
                                let in_ad =
                                    self.ad_ranges().iter().any(|r| at >= r.start && at < r.end);
                                let label = if in_ad {
                                    format!("{} · 广告", clock(at))
                                } else {
                                    clock(at)
                                };
                                // 按文字实宽（中文约 10px / ASCII 约 6.2px + 左右内边距）居中到光标正上方
                                let est = label
                                    .chars()
                                    .map(|c| if c.is_ascii() { 6.2 } else { 10. })
                                    .sum::<f32>()
                                    + 13.;
                                let x = hf.clamp(0.05, 0.95);
                                let line: gpui::Hsla = p.line.into();
                                let ink: gpui::Hsla = p.ink.into();
                                let ad_c: gpui::Hsla =
                                    crate::theme::tokens::fixed_rgba_f5c04ed9().into();
                                div()
                                    .absolute()
                                    .left(gpui::relative(x))
                                    .ml(px(-est / 2.))
                                    .top(px(-25.))
                                    .h(px(19.))
                                    .px(px(6.))
                                    .flex()
                                    .items_center()
                                    .justify_center()
                                    .rounded(px(4.))
                                    .border_1()
                                    .border_color(if in_ad { ad_c } else { line })
                                    .bg(p.panel)
                                    .font_family("Consolas")
                                    .text_size(crate::ui::fs(10.))
                                    .text_color(if in_ad { ad_c } else { ink })
                                    .child(label)
                            })),
                    )
                    .child(
                        div()
                            .font_family("Consolas")
                            .text_size(crate::ui::fs(11.))
                            .text_color(p.dim)
                            .child(clock(duration)),
                    )
                    .child(
                        div()
                            .flex_none()
                            .ml(px(4.))
                            .child(self.volume_inline(p, cx, "rdx-vol", 84., false)),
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
                            .child(ui::cover(
                                self.rt.art(),
                                ui::initial_of(&ep.show),
                                46.,
                                &ep.id,
                                6.,
                            )),
                    )
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .gap(px(3.))
                            .child(
                                div()
                                    .truncate()
                                    .text_size(crate::ui::fs(15.))
                                    .font_weight(gpui::FontWeight::SEMIBOLD)
                                    .text_color(p.ink)
                                    .whitespace_nowrap()
                                    .overflow_hidden()
                                    .child(ep.title.clone()),
                            )
                            .child(
                                div()
                                    .truncate()
                                    .text_size(crate::ui::fs(10.))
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
                                    .text_size(crate::ui::fs(11.))
                                    .text_color(self.rt.motion().hover_color(
                                        "rdx-back15",
                                        p.muted,
                                        p.ink,
                                    ))
                                    .cursor_pointer()
                                    .child(self.rt.motion().hover_probe("rdx-back15", "rdx-back15"))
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
                                if self.library.playing() {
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
                                    .text_size(crate::ui::fs(11.))
                                    .text_color(self.rt.motion().hover_color(
                                        "rdx-fwd30",
                                        p.muted,
                                        p.ink,
                                    ))
                                    .cursor_pointer()
                                    .child(self.rt.motion().hover_probe("rdx-fwd30", "rdx-fwd30"))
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
                            if self.prefs.word_mode() {
                                "逐词".into()
                            } else {
                                "逐句".into()
                            },
                            !self.prefs.word_mode(),
                        )
                        .id("rdx-chip-word")
                        .tooltip(ui::tip("切换字幕显示：逐句 / 逐词高亮"))
                        .on_click(cx.listener(|this, _, _, cx| {
                            *this.prefs.word_mode_mut() = !this.prefs.word_mode();
                            this.save();
                            cx.notify();
                        })),
                    )
                    .child(
                        chip(crate::app::speed_label(self.prefs.speed()), false)
                            .id("rdx-chip-speed")
                            .tooltip(ui::tip("点击切换播放倍速（0.5×–3×，保音高）"))
                            .on_click(cx.listener(|this, _, _, cx| {
                                // 档位见 `crate::app::SPEED_RATES`（0.5–3×），点一下顺延一格
                                let next = crate::app::next_speed(this.prefs.speed());
                                *this.prefs.speed_mut() = next;
                                this.save();
                                this.toast(
                                    format!("播放速度：{}", crate::app::speed_label(next)),
                                    cx,
                                );
                                cx.notify();
                            })),
                    )
                    .child(
                        chip(
                            if self.prefs.bilingual() {
                                "双语".into()
                            } else if self.prefs.lang() == crate::store::LangMode::Zh {
                                "中文".into()
                            } else {
                                "EN".into()
                            },
                            self.prefs.bilingual(),
                        )
                        .id("rdx-chip-lang")
                        .tooltip(ui::tip("点击切换字幕语言：中文 → EN → 双语"))
                        .on_click(cx.listener(|this, _, _, cx| {
                            *this.prefs.bilingual_mut() = !this.prefs.bilingual();
                            this.save();
                            cx.notify();
                        })),
                    )
                    .child(
                        // 真壳 `.btn.ghost.dst-dock`：12px / padding 0 14 / 边 #2b3132（line）
                        div()
                            .id("rdx-clip")
                            .relative()
                            .tooltip(ui::tip("把当前高亮句收进摘录本（可用来生成个人电台）"))
                            .h(px(30.))
                            .px(px(14.))
                            .flex()
                            .items_center()
                            .gap(px(6.))
                            .rounded(p.r(6.))
                            .border_1()
                            .border_color(self.rt.motion().hover_color(
                                "rdx-clip",
                                p.line,
                                p.accent_ink,
                            ))
                            .text_size(crate::ui::fs(12.))
                            .text_color(p.soft)
                            .cursor_pointer()
                            .child(self.rt.motion().hover_probe("rdx-clip", "rdx-clip"))
                            .child(icons::icon("note", 12., p.soft))
                            .child(if self.library.excerpts().is_empty() {
                                "摘录".to_string()
                            } else {
                                format!("摘录 {}", self.library.excerpts().len())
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
                            *this.ui.sheet_mut() = Some(Sheet::Tools);
                            cx.notify();
                        },
                    ))),
            );

        let immersive = self.ui.immersive();
        let mut root_div = div()
            .relative()
            .flex()
            .flex_col()
            .flex_1()
            .min_w_0()
            .min_h_0()
            // 真壳 `body.player-open .app{display:none}` 后阅读器底色是透明的，
            // 透出 body 的底光（Glass2 三团粉蓝青 / LiquidGlass 三团蓝紫青）；
            // 其余主题仍用实色 --bg。
            .when(!p.pack.island(), |d| d.bg(p.bg));
        if !immersive {
            root_div = root_div.child(top);
        }
        // 列尾留白：最后一句别贴着 dock（原 `.pb(96)`）
        let scroller = column.child(div().h(px(if immersive { 24. } else { 96. })).flex_none());
        // console：`.transcript::before/::after` 两条 1px 竖线固定在版心两侧（中点 ±380）
        let mut body = div().relative().flex_1().min_h_0().flex().flex_col();
        if let Some(sb) = self.speaker_bar(p, cx) {
            body = body.child(sb);
        }
        if console_skin && !immersive {
            let edge = ((width - 760.) / 2.).max(24.);
            body = body
                .child(
                    div()
                        .absolute()
                        .left(px(edge))
                        .top_0()
                        .bottom_0()
                        .w(px(1.))
                        .bg(p.line2),
                )
                .child(
                    div()
                        .absolute()
                        .right(px(edge))
                        .top_0()
                        .bottom_0()
                        .w(px(1.))
                        .bg(p.line2),
                );
        }
        let intensive = if immersive || p.pack == crate::theme::Pack::Surveillance {
            None
        } else {
            self.intensive_bar(p, 760., cx)
        };
        if let Some(bar) = intensive {
            body = body.child(
                div()
                    .w_full()
                    .flex()
                    .justify_center()
                    .px(px(if console_skin { 26. } else { 22. }))
                    .child(bar),
            );
        }
        root_div = root_div.child(body.child(scroller));
        // 真壳 `#jumpPill.on`：用户滚离当前句时浮在顶部（player-open 下 top:14px / left:47%）。
        if jump_away && let Some(a) = active {
            let pill = div()
                .id("rdx-jump-pill")
                .flex()
                .items_center()
                .gap(px(8.))
                .h(px(32.))
                .pl(px(12.))
                .pr(px(15.))
                .rounded_full()
                .border_1()
                .border_color(p.accent.opacity(0.38))
                .bg(p.panel2)
                .text_size(crate::ui::fs(11.5))
                .text_color(p.ink)
                .cursor_pointer()
                .shadow(vec![
                    gpui::BoxShadow::new(px(0.), px(16.), p.shadow().into()).blur_radius(px(36.)),
                ])
                .child(icons::icon("refresh", 12., p.ink))
                .child("回到当前句")
                .on_click(cx.listener(move |this, _, _, cx| {
                    *this.ui.reader_anchor_mut() = Some(a);
                    cx.notify();
                }));
            root_div = root_div.child(
                div()
                    .absolute()
                    .top(px(14.))
                    .left(px(width * 0.47 - 66.))
                    .child(pill),
            );
        }
        if !immersive && p.kind == crate::theme::Kind::Console {
            root_div = root_div.child(dock);
        }
        root_div
    }
}
