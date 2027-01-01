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
        let id = crate::settings::canonical_module(id);
        !self
            .prefs
            .off_modules()
            .iter()
            .any(|m| crate::settings::canonical_module(m) == id)
    }

    /// 内置插件（`plugin:<id>`）开关；与模块开关共享同一份 off_modules。
    pub fn plugin_on(&self, id: &str) -> bool {
        self.module_on(&format!("plugin:{id}"))
    }

    /// 官方 13 个面板顺序里，`set_sec` 是下标；0 是播放设置。
    pub fn pane_of(&self) -> &'static str {
        PANES.get(self.ui.set_sec()).map(|x| x.0).unwrap_or("play")
    }
    pub(crate) fn pick_now(&self, f: Pick) -> usize {
        // 表在 `settings/spec.rs`：文案、选项、落盘值同一份（以前三处数组各写一遍）
        crate::settings::index_of(f, &self.prefs)
    }
    pub(crate) fn apply_pick(&mut self, f: Pick, i: usize) {
        let Some((_, v)) = crate::settings::pick_spec(f).opts.get(i).copied() else {
            return;
        };
        crate::settings::pick_write(f, &mut self.prefs, v);
        // 落盘之外还要通知下游的，都挂在下面（表本身只碰 Prefs，所以能单测）
        match f {
            Pick::Speed => self.rt.audio().set_speed(self.prefs.speed()),
            Pick::Advance => {
                // 实时识别进行中改提前量要立刻生效：解码预读窗口 + 识别线程的目标一起更新。
                let secs = self.prefs.advance_secs().min(600);
                if self.rt.live_on() {
                    self.rt.audio().live_lead(secs);
                }
            }
            Pick::VolCap => {
                self.apply_volume();
            }
            Pick::Lang => {
                *self.prefs.bilingual_mut() = self.prefs.lang() != crate::store::LangMode::En
            }
            Pick::Refresh => {
                // 真壳：刚开启定时刷新且还没记录过时间，就从现在开始计时
                if self.prefs.auto_refresh_h() > 0 && self.prefs.last_refresh_at() == 0 {
                    *self.prefs.last_refresh_at_mut() = crate::app::AppState::now_ms();
                }
            }
            Pick::TrEngine => *self.rt.tr_status_mut() = None,
            Pick::TrTarget => *self.rt.tr_status_mut() = None,
            Pick::AiProvider => {
                self.rt.ai_models_mut().clear();
                *self.rt.ai_models_status_mut() = None;
            }
            _ => {}
        }
    }
    pub(crate) fn slide_now(&self, s: Slide) -> usize {
        let steps = slide_steps(s);
        let cur = match s {
            Slide::Scale => self.prefs.reader_scale(),
            Slide::Lh => self.prefs.reader_lh(),
            Slide::Width => self.prefs.reader_w(),
            Slide::Gap => self.prefs.reader_gap(),
            Slide::Pending => self.prefs.reader_pending(),
            Slide::FontScale => self.prefs.font_scale(),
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
            Slide::Scale => *self.prefs.reader_scale_mut() = v,
            Slide::Lh => *self.prefs.reader_lh_mut() = v,
            Slide::Width => *self.prefs.reader_w_mut() = v,
            Slide::Gap => *self.prefs.reader_gap_mut() = v,
            Slide::Pending => *self.prefs.reader_pending_mut() = v,
            Slide::FontScale => {
                let scale = mt_core::theme::clamp_font_scale(v);
                *self.prefs.font_scale_mut() = scale;
                crate::ui::set_font_scale(scale);
            }
        }
    }

    /// 官方 `<input type="range">` 的样子：150×18 的轨道，填充到当前档，
    /// 上面一个 16px 圆钮；整条按档位切成可点格子，点哪儿就到哪档。
    pub(crate) fn slider_row(
        &mut self,
        p: &Palette,
        s: Slide,
        value: &str,
        cx: &mut Context<Self>,
    ) -> Div {
        let (title, sub) = crate::settings::slide_spec(s);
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
                    .text_size(crate::ui::fs(11.))
                    .text_color(p.muted)
                    .child(value.to_string()),
            );
        row(p, title, sub, control)
    }
    pub(crate) fn apply_togg(&mut self, t: Togg, cx: &mut Context<Self>) {
        match t {
            Togg::AutoNext => *self.prefs.auto_next_mut() = !self.prefs.auto_next(),
            Togg::Remember => *self.prefs.remember_mut() = !self.prefs.remember(),
            Togg::SingleStream => {
                *self.prefs.single_stream_mut() = !self.prefs.single_stream();
            }
            Togg::SkipAds => {
                *self.prefs.skip_ads_mut() = !self.prefs.skip_ads();
                self.toast(
                    if self.prefs.skip_ads() {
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
                *self.prefs.skip_chapter_ads_mut() = !self.prefs.skip_chapter_ads();
                self.toast(
                    if self.prefs.skip_chapter_ads() {
                        "已开启广告章节跳过。"
                    } else {
                        "已关闭广告章节跳过。"
                    },
                    cx,
                );
            }
            Togg::SkipSilence => {
                *self.prefs.skip_silence_mut() = !self.prefs.skip_silence();
                *self.rt.graph_mut() = None;
                self.rt.graph_key_mut().clear();
                self.rt.graph_fail_mut().clear();
                self.toast(
                    if self.prefs.skip_silence() {
                        "已开启跳过静音：正在分析当前集音频图。"
                    } else {
                        "已关闭跳过静音。"
                    },
                    cx,
                );
            }
            Togg::Loudness => {
                *self.prefs.loudness_mut() = !self.prefs.loudness();
                *self.rt.graph_mut() = None;
                self.rt.graph_key_mut().clear();
                self.rt.graph_fail_mut().clear();
                if !self.prefs.loudness() {
                    self.apply_volume();
                }
                self.toast(
                    if self.prefs.loudness() {
                        "已开启响度均衡：正在分析当前集音频图。"
                    } else {
                        "已关闭响度均衡。"
                    },
                    cx,
                );
            }
            Togg::Bilingual => {
                *self.prefs.bilingual_mut() = !self.prefs.bilingual();
                *self.prefs.lang_mut() = if self.prefs.bilingual() {
                    crate::store::LangMode::Both
                } else {
                    crate::store::LangMode::En
                };
            }
            Togg::Subtitles => *self.prefs.subtitles_on_mut() = !self.prefs.subtitles_on(),
            Togg::Translate => *self.prefs.translate_auto_mut() = !self.prefs.translate_auto(),
            Togg::AutoDownload => {
                *self.prefs.auto_download_mut() = !self.prefs.auto_download();
            }
            Togg::AutoDeletePlayed => {
                *self.prefs.auto_delete_played_mut() = !self.prefs.auto_delete_played();
            }
            Togg::AutoDeleteNotInQueue => {
                *self.prefs.auto_delete_not_in_queue_mut() = !self.prefs.auto_delete_not_in_queue();
            }
            Togg::AutoKeepFavorites => {
                *self.prefs.auto_keep_favorites_mut() = !self.prefs.auto_keep_favorites();
            }
            Togg::AutoNotify => {
                *self.prefs.auto_notify_mut() = !self.prefs.auto_notify();
            }
            Togg::ReducedMotion => {
                let on = !self.prefs.reduced_motion();
                *self.prefs.reduced_motion_mut() = on;
                crate::motion::set_reduced_motion(on);
                cx.set_reduce_motion(crate::motion::reduced_motion());
                self.toast(
                    if on {
                        "已开启减弱动效：过渡与弹簧会直接到位。"
                    } else if crate::motion::env_reduced_motion() {
                        "已关闭设置项；但环境变量 MYT_REDUCED_MOTION 仍强制开启减弱动效。"
                    } else {
                        "已关闭减弱动效。"
                    },
                    cx,
                );
            }
            Togg::HighContrast => {
                let on = !self.prefs.high_contrast();
                *self.prefs.high_contrast_mut() = on;
                self.toast(
                    if on {
                        "已开启高对比度。"
                    } else {
                        "已关闭高对比度。"
                    },
                    cx,
                );
            }
            Togg::Eink => {
                let on = !self.prefs.eink();
                *self.prefs.eink_mut() = on;
                self.toast(
                    if on {
                        "已开启 E-Ink 模式：灰度化并关闭背景与特效。"
                    } else {
                        "已关闭 E-Ink 模式。"
                    },
                    cx,
                );
            }
            Togg::GlobalHotkeys => {
                let on = !self.prefs.global_hotkeys();
                *self.prefs.global_hotkeys_mut() = on;
                // 热键线程按实时开关对齐注册：关闭时释放系统热键，开启时重新注册。
                self.rt
                    .hotkey_on()
                    .store(on, std::sync::atomic::Ordering::Relaxed);
                if !on {
                    self.rt.hotkey_failed_mut().clear();
                }
                self.toast(
                    if on {
                        "已开启全局热键与系统媒体控制，正在注册系统热键。"
                    } else {
                        "已关闭全局热键与系统媒体控制，已释放系统热键。"
                    },
                    cx,
                );
            }
            Togg::PreservePitch => {
                let on = !self.prefs.preserve_pitch();
                *self.prefs.preserve_pitch_mut() = on;
                self.rt.audio().set_preserve_pitch(on);
                self.toast(
                    if on {
                        "已开启保音高变速：变速时人声音高不变。"
                    } else {
                        "已关闭保音高变速：改回线性重采样。"
                    },
                    cx,
                );
            }
            Togg::Module(id) => {
                let id = crate::settings::canonical_module(id);
                let was = self.module_on(id);
                if was {
                    if !self.prefs.off_modules().iter().any(|m| m == id) {
                        self.prefs.off_modules_mut().push(id.to_string());
                    }
                } else {
                    self.prefs
                        .off_modules_mut()
                        .retain(|m| crate::settings::canonical_module(m) != id);
                }
                // 悬浮窗是「开窗」而不是纯开关：打开时真开迷你窗，关掉时真关窗口
                if id == "floatWindow" {
                    if was {
                        cx.spawn(async move |_, cx| {
                            cx.update(crate::floatwin::close);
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
    ///
    /// 标题、说明、选项文字全部来自 `settings/spec.rs` 的表——pane 里只写枚举，
    /// 加一项不用再改调用点。
    pub(crate) fn pick_row(&mut self, p: &Palette, f: Pick, cx: &mut Context<Self>) -> Div {
        let spec = crate::settings::pick_spec(f);
        let title = spec.title;
        let sub = spec.sub;
        let now = self.pick_now(f);
        let label = spec.label_at(now).unwrap_or("").to_string();
        let id = f as u8;
        let n = spec.len().max(1);
        // 真壳 `.setting-row select` 是内容宽度、`max-width:230px`，不是固定 58
        let widest = spec.widest_chars() as f32;
        let sel_w = if matches!(f, Pick::AiProvider) {
            // 真壳 `.setting-row select` 受浏览器原生下拉最小宽度影响实测 154px（OpenAI）
            154.
        } else {
            (widest * 7.6 + 42.).clamp(58., 230.)
        };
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
            .rounded(if p.pack.poster() {
                p.r(8.)
            } else if p.sharp {
                px(0.)
            } else {
                px(4.)
            })
            .text_size(crate::ui::fs(12.5))
            .text_color(p.ink)
            .cursor_pointer()
            // 描边渐变靠探针写表 + 每帧重绘取值（探针放在最前面，命中落在文字上层）
            .border_color(
                self.rt
                    .motion()
                    .hover_color(format!("pick-sel-{id}"), p.line, p.dim),
            )
            .child(
                self.rt
                    .motion()
                    .hover_probe(format!("pick-sel-{id}"), format!("pick-sel-{id}")),
            )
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
                *this.ui.sel_menu_mut() = Some((id, pl.x, pl.y));
                *this.ui.sel_rect_mut() = Some((pl.x, pl.y, pl.w, pl.h));
                cx.notify();
            }));
        // 验收钩子：`MYT_SEL=<Pick 下标>` 把这一项的下拉直接打开（位置固定在右栏中部，
        // 不是真壳的点击落点）。存在的理由：本机 150% 缩放下合成点击进不了窗口
        // （`SetCursorPos`/`PostMessage` 都试过，连 hover 都收不到），而"下拉里每行文案对不对"
        // 必须能被自动化截到，否则 `label_at` 这类改动只能靠人点。
        if self.ui.sel_menu().is_none()
            && crate::probe::num::<u32>("MYT_SEL") == Some(u32::from(id))
        {
            let (px_, py_) = (760., 150.);
            *self.ui.sel_menu_mut() = Some((id, px_, py_));
            *self.ui.sel_rect_mut() = Some((px_, py_, sel_w.max(88.), 8. + n as f32 * 27.));
        }
        if let Some((open_id, x, y)) = self.ui.sel_menu()
            && open_id == id
        {
            let mut menu = div()
                .flex()
                .flex_col()
                .py(px(4.))
                .w(px(sel_w.max(88.)))
                .bg(if p.pack.poster() {
                    p.overlay_bg()
                } else {
                    p.panel
                })
                .border_1()
                .border_color(p.surface_line())
                .rounded(if p.pack.poster() {
                    p.r(8.)
                } else if p.sharp {
                    px(0.)
                } else {
                    px(4.)
                });
            if !p.sharp {
                menu = menu.shadow(vec![
                    BoxShadow::new(px(0.), px(10.), p.shadow().into()).blur_radius(px(26.)),
                ]);
            }
            for i in 0..spec.len() {
                let Some(opt) = spec.label_at(i) else {
                    continue;
                };
                let on = i == now;
                menu = menu.child(
                    div()
                        .id(("pick-opt", i))
                        .h(px(27.))
                        .px(px(10.))
                        .flex()
                        .items_center()
                        .text_size(crate::ui::fs(12.5))
                        .text_color(if on { p.accent } else { p.ink })
                        .when(on, |d| d.bg(p.accent.opacity(0.12)))
                        .cursor_pointer()
                        .relative()
                        .child(self.rt.motion().hover_wash(
                            format!("pick-opt-{id}-{i}"),
                            gpui::Hsla::from(p.wash()),
                            p.r(0.),
                        ))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.apply_pick(f, i);
                            *this.ui.sel_menu_mut() = None;
                            this.save();
                            cx.notify();
                        }))
                        .child(opt.to_string()),
                );
            }
            // 关闭交给根节点（按真实落点判别，见 app.rs 的 sel_rect），
            // 这里只负责在 place 算好的坐标把菜单画出来。
            control = control.child(
                gpui::deferred(gpui::anchored().position(point(px(x), px(y))).child(menu))
                    .with_priority(41),
            );
        }
        row(p, title, sub, control)
    }
    pub(crate) fn toggle_row(
        &mut self,
        p: &Palette,
        t: Togg,
        on: bool,
        cx: &mut Context<Self>,
    ) -> Div {
        let (title, sub) = crate::settings::togg_spec(&t).unwrap_or(("", ""));
        let sw = ui::switch(p, on)
            .id(title)
            .cursor_pointer()
            .on_click(cx.listener(move |this, _, _, cx| {
                this.apply_togg(t.clone(), cx);
            }));
        row(p, title, sub, sw)
    }
    /// 依赖未满足时的开关行：整行降低对比度且开关不可点。
    pub(crate) fn toggle_row_disabled(&mut self, p: &Palette, t: Togg, on: bool) -> Div {
        let (title, sub) = crate::settings::togg_spec(&t).unwrap_or(("", ""));
        let sw = ui::switch(p, on).id(title).opacity(0.5);
        row(p, title, sub, sw).opacity(0.48)
    }
    /// 模块开关：文案来自 `PAGE_MODULES` / `PLAYER_MODULES`，不进静态表。
    pub(crate) fn toggle_row_module(
        &mut self,
        p: &Palette,
        id: &'static str,
        name: &'static str,
        on: bool,
        cx: &mut Context<Self>,
    ) -> Div {
        let sw = ui::switch(p, on)
            .id(name)
            .cursor_pointer()
            .on_click(cx.listener(move |this, _, _, cx| {
                this.apply_togg(Togg::Module(id), cx);
            }));
        row(p, name, "", sw)
    }
}
