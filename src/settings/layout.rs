//! 设置页：1:1 对齐官方 `#page-settings` —— 左侧 `.settings-menu`（200px 列，13 个 pane 按钮）
//! + 右侧 `.card.card-pad` 面板。行样式取 `.setting-row`（上下 14px、下 1px 线、左 strong 右控件）。

use crate::app::AppState;
use crate::icons;
use crate::theme::Palette;
use crate::ui;

use crate::settings::*;

impl AppState {
    /// 模块关掉时把元素换成空 div（gpui 0.3 没有 `display:none` 的 builder）。
    pub fn gate<E: IntoElement>(&self, on: bool, el: E) -> AnyElement {
        if on {
            el.into_any_element()
        } else {
            div().into_any_element()
        }
    }
    pub fn module_on(&self, id: &str) -> bool {
        !self.prefs.off_modules.iter().any(|m| m == id)
    }

    /// 官方 13 个面板顺序里，`set_sec` 是下标；0 是播放设置。
    pub fn pane_of(&self) -> &'static str {
        PANES.get(self.ui.set_sec).map(|x| x.0).unwrap_or("play")
    }
    pub(crate) fn pick_now(&self, f: Pick) -> usize {
        match f {
            Pick::Speed => [0.75f32, 1., 1.25, 1.5, 1.75, 2.]
                .iter()
                .position(|s| (self.prefs.speed - s).abs() < 0.01)
                .unwrap_or(1),
            Pick::QueueOrder => match self.prefs.queue_order.as_str() {
                "unplayed" => 1,
                "shuffle" => 2,
                _ => 0,
            },
            Pick::VolCap => [1.0f32, 0.9, 0.8, 0.7]
                .iter()
                .position(|v| (self.prefs.vol_cap - v).abs() < 0.01)
                .unwrap_or(0),
            Pick::SkipLevel => (self.prefs.skip_level.max(1) - 1) as usize,
            Pick::Advance => match self.prefs.advance_secs {
                0 => 0,
                15 => 1,
                30 => 2,
                120 => 4,
                300 => 5,
                _ => 3,
            },
            Pick::Lang => match self.prefs.lang.as_str() {
                "en" => 0,
                "zh" => 1,
                _ => 2,
            },
            Pick::Font => [15.0f32, 16., 17., 18., 19.]
                .iter()
                .position(|v| (self.prefs.font_size - v).abs() < 0.01)
                .unwrap_or(2),
            Pick::Refresh => match self.prefs.auto_refresh_h {
                1 => 1,
                2 => 2,
                4 => 3,
                8 => 4,
                12 => 5,
                24 => 6,
                72 => 7,
                _ => 0,
            },
        }
    }
    pub(crate) fn apply_pick(&mut self, f: Pick, i: usize) {
        match f {
            Pick::Speed => {
                self.prefs.speed = [0.75f32, 1., 1.25, 1.5, 1.75, 2.]
                    .get(i)
                    .copied()
                    .unwrap_or(1.);
                self.rt.audio.set_speed(self.prefs.speed);
            }
            Pick::QueueOrder => {
                self.prefs.queue_order = ["sequential", "unplayed", "shuffle"]
                    .get(i)
                    .unwrap_or(&"sequential")
                    .to_string()
            }
            Pick::VolCap => {
                self.prefs.vol_cap = [1.0f32, 0.9, 0.8, 0.7].get(i).copied().unwrap_or(1.);
                let v = self.rt.volume.min(self.prefs.vol_cap);
                self.rt.audio.set_volume(v);
            }
            Pick::SkipLevel => self.prefs.skip_level = (i as u8 + 1).min(3),
            Pick::Lang => {
                self.prefs.lang = ["en", "zh", "both"].get(i).unwrap_or(&"both").to_string();
                self.prefs.bilingual = self.prefs.lang != "en";
            }
            Pick::Font => {
                self.prefs.font_size = [15.0f32, 16., 17., 18., 19.].get(i).copied().unwrap_or(17.)
            }
            Pick::Advance => {
                self.prefs.advance_secs =
                    [0u32, 15, 30, 60, 120, 300].get(i).copied().unwrap_or(60);
            }
            Pick::Refresh => {
                self.prefs.auto_refresh_h =
                    [0u32, 1, 2, 4, 8, 12, 24, 72].get(i).copied().unwrap_or(0)
            }
        }
    }
    pub(crate) fn slide_now(&self, s: Slide) -> usize {
        let steps = slide_steps(s);
        let cur = match s {
            Slide::Scale => self.prefs.reader_scale,
            Slide::Lh => self.prefs.reader_lh,
            Slide::Width => self.prefs.reader_w,
            Slide::Gap => self.prefs.reader_gap,
            Slide::Pending => self.prefs.reader_pending,
        };
        steps
            .iter()
            .enumerate()
            .min_by(|a, b| {
                (a.1 - cur)
                    .abs()
                    .partial_cmp(&(b.1 - cur).abs())
                    .unwrap_or(std::cmp::Ordering::Equal)
            })
            .map(|(i, _)| i)
            .unwrap_or(0)
    }
    pub(crate) fn apply_slide(&mut self, s: Slide, i: usize) {
        let v = *slide_steps(s).get(i).unwrap_or(&0.);
        match s {
            Slide::Scale => self.prefs.reader_scale = v,
            Slide::Lh => self.prefs.reader_lh = v,
            Slide::Width => self.prefs.reader_w = v,
            Slide::Gap => self.prefs.reader_gap = v,
            Slide::Pending => self.prefs.reader_pending = v,
        }
    }

    /// 官方 `<input type="range">` 的样子：150×18 的轨道，填充到当前档，
    /// 上面一个 16px 圆钮；整条按档位切成可点格子，点哪儿就到哪档。
    pub(crate) fn slider_row(
        &mut self,
        p: &Palette,
        s: Slide,
        title: &'static str,
        sub: &'static str,
        value: &str,
        cx: &mut Context<Self>,
    ) -> Div {
        let steps = slide_steps(s);
        let n = steps.len();
        let idx = self.slide_now(s);
        let w = 150.0f32;
        let cell = w / n as f32;
        let frac = idx as f32 / (n - 1) as f32;
        let control = div()
            .flex()
            .items_center()
            .gap(px(10.))
            .child(
                div()
                    .relative()
                    .w(px(w))
                    .h(px(18.))
                    .child(
                        div()
                            .absolute()
                            .left(px(0.))
                            .right(px(0.))
                            .top(px(7.))
                            .h(px(4.))
                            .rounded_full()
                            .bg(p.track),
                    )
                    .child(
                        div()
                            .absolute()
                            .left(px(0.))
                            .top(px(7.))
                            .h(px(4.))
                            .w(px(w * frac))
                            .rounded_full()
                            .bg(p.accent),
                    )
                    .child(
                        div()
                            .absolute()
                            .left(px((w * frac - 6.).max(-2.)))
                            .top(px(1.))
                            .size(px(16.))
                            .rounded_full()
                            .bg(p.accent)
                            .border_2()
                            .border_color(p.panel),
                    )
                    .children((0..n).map(|i| {
                        div()
                            .id(("sl", i))
                            .absolute()
                            .left(px(cell * i as f32))
                            .top(px(0.))
                            .w(px(cell))
                            .h(px(18.))
                            .cursor_pointer()
                            .on_click(cx.listener(move |this, _, _, cx| {
                                this.apply_slide(s, i);
                                this.save();
                                cx.notify();
                            }))
                    })),
            )
            .child(
                div()
                    .w(px(52.))
                    .text_align(TextAlign::Right)
                    .text_size(px(11.))
                    .text_color(p.muted)
                    .child(value.to_string()),
            );
        row(p, title, sub, control)
    }
    pub(crate) fn apply_togg(&mut self, t: Togg, cx: &mut Context<Self>) {
        match t {
            Togg::AutoNext => self.prefs.auto_next = !self.prefs.auto_next,
            Togg::Remember => self.prefs.remember = !self.prefs.remember,
            Togg::SingleStream => {
                self.prefs.single_stream = !self.prefs.single_stream;
            }
            Togg::SkipAds => {
                self.prefs.skip_ads = !self.prefs.skip_ads;
                self.toast(
                    if self.prefs.skip_ads {
                        "已开启跳过：只对「离线音频 + 本机文字稿」的单集生效；误判可在播放器里手动拖回。"
                    } else {
                        "已关闭跳过。"
                    },
                    cx,
                );
                self.save();
                cx.notify();
                return;
            }
            Togg::SkipChapterAds => {
                self.prefs.skip_chapter_ads = !self.prefs.skip_chapter_ads;
                self.toast(
                    if self.prefs.skip_chapter_ads {
                        "已开启广告章节跳过。"
                    } else {
                        "已关闭广告章节跳过。"
                    },
                    cx,
                );
            }
            Togg::SkipSilence => {
                self.prefs.skip_silence = !self.prefs.skip_silence;
                self.rt.graph = None;
                self.rt.graph_key.clear();
                self.rt.graph_fail.clear();
                self.toast(
                    if self.prefs.skip_silence {
                        "已开启跳过静音：正在分析当前集音频图。"
                    } else {
                        "已关闭跳过静音。"
                    },
                    cx,
                );
            }
            Togg::Loudness => {
                self.prefs.loudness = !self.prefs.loudness;
                self.rt.graph = None;
                self.rt.graph_key.clear();
                self.rt.graph_fail.clear();
                if !self.prefs.loudness {
                    self.rt.audio.set_volume(self.rt.volume);
                }
                self.toast(
                    if self.prefs.loudness {
                        "已开启响度均衡：正在分析当前集音频图。"
                    } else {
                        "已关闭响度均衡。"
                    },
                    cx,
                );
            }
            Togg::Bilingual => {
                self.prefs.bilingual = !self.prefs.bilingual;
                self.prefs.lang = if self.prefs.bilingual { "both" } else { "en" }.to_string();
            }
            Togg::Subtitles => self.prefs.subtitles_on = !self.prefs.subtitles_on,
            Togg::Translate => self.prefs.translate_auto = !self.prefs.translate_auto,
            Togg::Module(id) => {
                let was = self.module_on(id);
                if was {
                    self.prefs.off_modules.push(id.to_string());
                } else {
                    self.prefs.off_modules.retain(|m| m != id);
                }
                // 悬浮窗是「开窗」而不是纯开关：打开时真开迷你窗，关掉时真关窗口
                if id == "floatWindow" {
                    if was {
                        cx.spawn(async move |_, cx| {
                            cx.update(|app| crate::floatwin::close(app));
                        })
                        .detach();
                    } else {
                        self.toggle_float(cx);
                    }
                }
            }
        }
        self.save();
        cx.notify();
    }

    /// 单选项：真壳是原生 `<select>`（58×32、字 12.5、padding 9/11、无圆角、右侧小箭头），
    /// 点开在下方弹一列选项。这里按同一尺寸画 select 壳，选项用 deferred 浮层。
    pub(crate) fn pick_row(
        &mut self,
        p: &Palette,
        f: Pick,
        title: &'static str,
        sub: &'static str,
        opts: &[&'static str],
        cx: &mut Context<Self>,
    ) -> Div {
        let now = self.pick_now(f);
        let label = opts.get(now).copied().unwrap_or("").to_string();
        let id = f as u8;
        let n = opts.len().max(1);
        // 真壳 `.setting-row select` 是内容宽度、`max-width:230px`，不是固定 58
        let widest = opts.iter().map(|o| o.chars().count()).max().unwrap_or(1) as f32;
        let sel_w = (widest * 7.6 + 42.).clamp(58., 230.);
        let mut control = div()
            .id(("pick-sel", id as usize))
            .relative()
            .flex()
            .items_center()
            .gap(px(6.))
            .w(px(sel_w))
            .h(px(32.))
            .px(px(11.))
            .bg(p.panel)
            .border_1()
            .border_color(p.line)
            .rounded(px(if p.sharp { 0. } else { 4. }))
            .text_size(px(12.5))
            .text_color(p.ink)
            .cursor_pointer()
            // 描边渐变靠探针写表 + 每帧重绘取值（探针放在最前面，命中落在文字上层）
            .border_color(crate::motion::hover_color(
                format!("pick-sel-{id}"),
                p.line,
                p.dim,
            ))
            .child(crate::motion::hover_probe(
                format!("pick-sel-{id}"),
                format!("pick-sel-{id}"),
            ))
            .child(div().flex_1().child(label.clone()))
            .child(icons::icon("chev-d", 10., p.muted))
            .on_click(cx.listener(move |this, ev: &gpui::ClickEvent, window, cx| {
                let pos = ev.position();
                // 弹层定位交给 place：能放下就落在下方，下方放不下自动翻到上方，
                // 最后夹进窗口（原来的写死 (x-40, y+14) 在贴边时会伸出窗/压到迷你条）。
                let mw = sel_w.max(88.);
                let mh = 8. + n as f32 * 27.;
                let vp = (
                    f32::from(window.viewport_size().width).max(320.),
                    f32::from(window.viewport_size().height).max(240.),
                );
                let anchor =
                    crate::place::Rect::new(pos.x.as_f32() - 40., pos.y.as_f32(), sel_w, 0.);
                let pl = crate::place::place(
                    anchor,
                    (mw, mh),
                    vp,
                    crate::place::Side::Bottom,
                    crate::place::AlignX::Start,
                    8.,
                    14.,
                );
                this.ui.sel_menu = Some((id, pl.x, pl.y));
                this.ui.sel_rect = Some((pl.x, pl.y, pl.w, pl.h));
                cx.notify();
            }));
        if let Some((open_id, x, y)) = self.ui.sel_menu {
            if open_id == id {
                let mut menu = div()
                    .flex()
                    .flex_col()
                    .py(px(4.))
                    .w(px(sel_w.max(88.)))
                    .bg(p.panel)
                    .border_1()
                    .border_color(p.line)
                    .rounded(px(if p.sharp { 0. } else { 4. }));
                if !p.sharp {
                    menu = menu.shadow(vec![
                        BoxShadow::new(px(0.), px(10.), p.shadow().into()).blur_radius(px(26.)),
                    ]);
                }
                for (i, opt) in opts.iter().enumerate() {
                    let on = i == now;
                    menu = menu.child(
                        div()
                            .id(("pick-opt", i))
                            .h(px(27.))
                            .px(px(10.))
                            .flex()
                            .items_center()
                            .text_size(px(12.5))
                            .text_color(if on { p.accent } else { p.ink })
                            .when(on, |d| d.bg(p.accent.opacity(0.12)))
                            .cursor_pointer()
                            .relative()
                            .child(crate::motion::hover_wash(
                                format!("pick-opt-{id}-{i}"),
                                gpui::Hsla::from(p.wash()),
                                p.r(0.),
                            ))
                            .on_click(cx.listener(move |this, _, _, cx| {
                                this.apply_pick(f, i);
                                this.ui.sel_menu = None;
                                this.save();
                                cx.notify();
                            }))
                            .child((*opt).to_string()),
                    );
                }
                // 关闭交给根节点（按真实落点判别，见 app.rs 的 sel_rect），
                // 这里只负责在 place 算好的坐标把菜单画出来。
                control = control.child(
                    gpui::deferred(gpui::anchored().position(point(px(x), px(y))).child(menu))
                        .with_priority(41),
                );
            }
        }
        row(p, title, sub, control)
    }
    pub(crate) fn toggle_row(
        &mut self,
        p: &Palette,
        t: Togg,
        title: &'static str,
        sub: &'static str,
        on: bool,
        cx: &mut Context<Self>,
    ) -> Div {
        let sw = ui::switch(p, on)
            .id(title)
            .cursor_pointer()
            .on_click(cx.listener(move |this, _, _, cx| {
                this.apply_togg(t.clone(), cx);
            }));
        row(p, title, sub, sw)
    }
}
