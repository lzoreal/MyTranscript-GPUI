use crate::app::*;
use crate::theme::{Kind, Shell};
use gpui::{Animation, AnimationExt, Context, IntoElement, KeyDownEvent, Window, div, px};
impl Render for AppState {
    fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        static FIRST_RENDER: std::sync::atomic::AtomicBool =
            std::sync::atomic::AtomicBool::new(true);
        if FIRST_RENDER
            .compare_exchange(
                true,
                false,
                std::sync::atomic::Ordering::Relaxed,
                std::sync::atomic::Ordering::Relaxed,
            )
            .is_ok()
        {
            crate::log::boot("first_render_enter");
        }
        // hover 事件要能立刻把当前窗口标脏（以前只能等空闲 tick 400ms 一轮，hover 先卡半秒）。
        self.ensure_motion_waker(cx);
        self.ensure_theme_fonts(cx);
        // 构树耗时探针：`MYT_PROF=1` 每帧一行，平时只在超过 3ms 时打。
        // 为什么用 Drop 而不是在函数末尾打：阅读页那条分支是提前 `return root` 的，
        // 末尾那句永远走不到——曾经因此以为「阅读页构树很快」，其实是没在量。
        let _build = BuildTimer::new(self.ui.page());
        // 入场动画的「世代」：内容一换就自增，元素 id 变了才会重新 mount 并重播一次动画。
        // 放在 render 头部而不是每个 `ui.page = ...` 调用点，是为了不漏掉任何路由入口。
        if self.ui.page() != self.ui.page_last() {
            *self.ui.page_last_mut() = self.ui.page();
            *self.ui.page_gen_mut() += 1;
            // 换页回到顶部：`#scroller` 是跨页复用的同一个滚动容器，不归零就会把上一页
            // 滚到中段的偏移带进新页面（例如从长列表进设置时标题和二级导航被裁掉）。
            self.ui
                .scroll()
                .set_offset(gpui::point(gpui::px(0.), gpui::px(0.)));
            // 进入字幕/阅读页时不默认展开任何侧栏：剧集栏与笔记栏都先收起，
            // 保持正文居中；用户按顶栏「剧集 / 笔记」再单独展开。
            if self.ui.page() == Page::Reader {
                *self.ui.reader_series_open_mut() = false;
                *self.ui.reader_series_anim_mut() = 0;
                *self.ui.reader_notes_open_mut() = false;
                *self.ui.reader_notes_anim_mut() = 0;
            }
        }
        if self.ui.sheet() != self.ui.sheet_last() {
            let prev = self.ui.sheet_last();
            let cur = self.ui.sheet();
            *self.ui.sheet_last_mut() = cur;
            *self.ui.sheet_gen_mut() += 1;
            // 关掉/切走/换浮层：把上一个继续画一小段退场残影；同一浮层重新打开则直接取消残影。
            if let Some(cur_kind) = cur
                && matches!(self.ui.sheet_closing(), Some((ck, _)) if ck == cur_kind)
            {
                *self.ui.sheet_closing_mut() = None;
            }
            if let Some(prev_kind) = prev
                && cur != Some(prev_kind)
            {
                let g = self.ui.sheet_gen();
                *self.ui.sheet_closing_mut() = Some((prev_kind, g));
                let ms = crate::motion::anim_ms(sheet_close_ms(prev_kind) + 40);
                cx.spawn(async move |this, cx| {
                    cx.background_executor()
                        .timer(std::time::Duration::from_millis(ms))
                        .await;
                    let _ = this.update(cx, |this, cx| {
                        if matches!(this.ui.sheet_closing(), Some((_, cg)) if cg == g) {
                            *this.ui.sheet_closing_mut() = None;
                            cx.notify();
                        }
                    });
                })
                .detach();
            }
        }
        if self.ui.toast() != self.ui.toast_last() {
            *self.ui.toast_last_mut() = self.ui.toast().clone();
            *self.ui.toast_gen_mut() += 1;
        }
        // 播放器覆盖层：开合都递增世代；关掉后保留退场层，160ms 后再卸载。
        if self.ui.player_open() != self.ui.player_open_last() {
            let prev = self.ui.player_open_last();
            let open = self.ui.player_open();
            *self.ui.player_open_last_mut() = open;
            *self.ui.player_gen_mut() += 1;
            let g = self.ui.player_gen();
            if open {
                *self.ui.player_closing_mut() = None;
            } else if prev && !crate::motion::reduced_motion() {
                *self.ui.player_closing_mut() = Some(g);
                let ms = crate::motion::anim_ms(crate::motion::PLAYER_EXIT_MS + 40);
                cx.spawn(async move |this, cx| {
                    cx.background_executor()
                        .timer(std::time::Duration::from_millis(ms))
                        .await;
                    let _ = this.update(cx, |this, cx| {
                        if this.ui.player_closing() == Some(g) {
                            *this.ui.player_closing_mut() = None;
                            cx.notify();
                        }
                    });
                })
                .detach();
            }
        }
        // 页内 tab / 设置分组切换世代：只在对应页面里记录，避免离页改状态导致入场叠动画。
        if self.ui.page() == Page::Discover {
            if self.ui.disc_tab() != self.ui.disc_tab_last() {
                *self.ui.disc_tab_last_mut() = self.ui.disc_tab();
                *self.ui.disc_tab_gen_mut() += 1;
            }
        } else {
            *self.ui.disc_tab_last_mut() = self.ui.disc_tab();
        }
        if self.ui.page() == Page::Settings {
            if self.ui.set_sec() != self.ui.set_sec_last() {
                *self.ui.set_sec_last_mut() = self.ui.set_sec();
                *self.ui.set_sec_gen_mut() += 1;
            }
        } else {
            *self.ui.set_sec_last_mut() = self.ui.set_sec();
        }
        // 迷你播放器：只在「不可见 → 可见」时递增世代；切集保持整条稳定，不闪出重来。
        let custom_non_dock = self
            .palette()
            .skeleton
            .is_some_and(|s| s.player != mt_core::theme::PlayerArchetype::Dock);
        let mini_wanted = !self.ui.player_open()
            && !self.ui.immersive()
            && (self.ui.page() != Page::Reader || custom_non_dock)
            && !self.prefs.pack().poster()
            && self.current_episode().is_some();
        if mini_wanted != self.ui.mini_visible_last() {
            *self.ui.mini_visible_last_mut() = mini_wanted;
            if mini_wanted {
                *self.ui.mini_gen_mut() += 1;
            }
        }
        // 查词面板：关闭时把上一份快照留给退场残影，140ms 后清掉。
        if self.ui.word().is_some() != self.ui.word_last().is_some() {
            let prev = self.ui.word_last().clone();
            let cur = self.ui.word().clone();
            *self.ui.word_last_mut() = cur.clone();
            *self.ui.word_gen_mut() += 1;
            let g = self.ui.word_gen();
            if cur.is_some() {
                *self.ui.word_closing_mut() = None;
            } else if let Some(prev_panel) = prev
                && !crate::motion::reduced_motion()
            {
                *self.ui.word_closing_mut() = Some((prev_panel, g));
                let ms = crate::motion::anim_ms(crate::motion::WORD_OUT_MS + 40);
                cx.spawn(async move |this, cx| {
                    cx.background_executor()
                        .timer(std::time::Duration::from_millis(ms))
                        .await;
                    let _ = this.update(cx, |this, cx| {
                        if matches!(this.ui.word_closing(), Some((_, cg)) if cg == g) {
                            *this.ui.word_closing_mut() = None;
                            cx.notify();
                        }
                    });
                })
                .detach();
            }
        }
        // 主题弹层：关闭后保留一小段退场层，120ms 后卸载。
        if self.ui.theme_pop_open() != self.ui.theme_pop_last() {
            let prev = self.ui.theme_pop_last();
            let open = self.ui.theme_pop_open();
            *self.ui.theme_pop_last_mut() = open;
            *self.ui.theme_pop_gen_mut() += 1;
            let g = self.ui.theme_pop_gen();
            if open {
                *self.ui.theme_pop_closing_mut() = None;
            } else if prev && !crate::motion::reduced_motion() {
                *self.ui.theme_pop_closing_mut() = Some(g);
                let ms = crate::motion::anim_ms(crate::motion::THEME_POP_OUT_MS + 40);
                cx.spawn(async move |this, cx| {
                    cx.background_executor()
                        .timer(std::time::Duration::from_millis(ms))
                        .await;
                    let _ = this.update(cx, |this, cx| {
                        if this.ui.theme_pop_closing() == Some(g) {
                            *this.ui.theme_pop_closing_mut() = None;
                            cx.notify();
                        }
                    });
                })
                .detach();
            }
        }
        // 输入焦点同步到窗口：`MYT_FIELD` 注入只改 `field_focus`，不走点击路径，
        // 而字符/IME 只有窗口焦点落在 `field_handle` 上才会送进 handler ——
        // 不补这一下，自动化打字全部丢失。
        if self.ui.field_focus() != self.ui.field_focus_last() {
            *self.ui.field_focus_last_mut() = self.ui.field_focus();
            if self.ui.field_focus().is_some() {
                let handle = self.ui.field_handle().clone();
                crate::log_debug!(
                    "form",
                    "sync focus -> {:?} before={}",
                    self.ui.field_focus().map(|f| f.key()),
                    handle.is_focused(window)
                );
                window.focus(&handle, cx);
                crate::log_debug!("form", "after focus={}", handle.is_focused(window));
            }
        }
        let wb = window.bounds();
        *self.ui.win_box_mut() = (
            wb.origin.x.as_f32(),
            wb.origin.y.as_f32(),
            wb.size.width.as_f32(),
            wb.size.height.as_f32(),
        );
        if !self.rt.keys_ready() {
            *self.rt.keys_ready_mut() = true;
            self.ui.keys().focus(window, cx);
        }
        let p = self.palette();
        let eink = self.prefs.eink();
        // 标题栏 / 窗口描边按当前主题染色（默认跟随系统，浅色系统会在顶上留一条白带）
        let bg8 = (
            (p.bg.r * 255.).round() as u8,
            (p.bg.g * 255.).round() as u8,
            (p.bg.b * 255.).round() as u8,
        );
        if self.rt.chrome_for() != Some(bg8) {
            *self.rt.chrome_for_mut() = Some(bg8);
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
        let vh: f32 = f32::from(window.viewport_size().height);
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
            .track_focus(self.ui.keys())
            // 点页面空白处让文本框失焦（字段自己会 stop_propagation，所以只清别人的）
            .on_mouse_down(
                gpui::MouseButton::Left,
                cx.listener(move |this, ev: &gpui::MouseDownEvent, window, cx| {
                    // 点空白收起设置页的下拉（select 自绘菜单）。注意必须判别落点：
                    // 按下时先收到 mousedown、再收到菜单项的 click；无脑清空会让选项永远点不中。
                    let (mx, my) = (f32::from(ev.position.x), f32::from(ev.position.y));
                    let wp = window.viewport_size();
                    let (w, h) = (wp.width.as_f32(), wp.height.as_f32());
                    this.chrome_pointer_down(mx, my, w, h, cx);
                    let hit = |r: Option<(f32, f32, f32, f32)>| {
                        r.is_some_and(|r| {
                            mx >= r.0 && mx <= r.0 + r.2 && my >= r.1 && my <= r.1 + r.3
                        })
                    };
                    let inside = hit(this.ui.sel_rect());
                    let mut menu = false;
                    if this.ui.theme_pop_open() {
                        // 按主题弹层上一帧真实绘制矩形判定；极少数首帧尚未采到 rect 时退回几何估算。
                        let right = if this.prefs.pack().poster() { 14. } else { 28. };
                        let rect = this.ui.theme_pop_rect().unwrap_or((
                            vw - right - 310.,
                            62.,
                            310.,
                            402.,
                        ));
                        let in_pop = mx >= rect.0
                            && mx <= rect.0 + rect.2
                            && my >= rect.1
                            && my <= rect.1 + rect.3;
                        let in_btn = my <= 70. && mx >= vw - 190.;
                        if !in_pop && !in_btn {
                            *this.ui.theme_pop_open_mut() = false;
                            this.poster_top_hide(cx);
                            menu = true;
                        }
                    }
                    if this.ui.sel_menu().is_some() && !inside {
                        *this.ui.sel_menu_mut() = None;
                        *this.ui.sel_rect_mut() = None;
                        menu = true;
                    }
                    // 节目页倍速下拉 / 单集页 ⋯ 更多菜单：点外面关闭
                    if this.ui.show_speed_menu().is_some() && !hit(this.ui.show_speed_menu()) {
                        *this.ui.show_speed_menu_mut() = None;
                        menu = true;
                    }
                    if this.ui.ep_more_menu().is_some() && !hit(this.ui.ep_more_menu()) {
                        *this.ui.ep_more_menu_mut() = None;
                        menu = true;
                    }
                    if this.ui.field_focus_mut().take().is_some() {
                        *this.ui.field_drag_mut() = None;
                        cx.notify();
                    } else if menu {
                        cx.notify();
                    }
                    // 点面板外部关词面板（真壳 capture 阶段 `!closest('#wordPanel,.word')`）。
                    // 面板内部自己 stop_propagation，所以这里收到的一定是外部点击。
                    if this.ui.word().is_some() {
                        this.word_close(cx);
                    }
                }),
            )
            // 指针移动：Folia 侧栏 / 搜索药丸的边缘唤出与 10s 静置计时。
            .on_mouse_move(cx.listener(|this, ev: &gpui::MouseMoveEvent, window, cx| {
                let wp = window.viewport_size();
                let (w, h) = (wp.width.as_f32(), wp.height.as_f32());
                this.chrome_pointer_move(
                    f32::from(ev.position.x),
                    f32::from(ev.position.y),
                    w,
                    h,
                    cx,
                );
            }))
            // 全局快捷键：空格 播放/暂停，←/→ 后退/前进，Esc 关浮层或收起播放器。
            // 搜索框拿到焦点时让位（那边要接收空格与字符）。
            .on_key_down(cx.listener(|this, ev: &KeyDownEvent, window, cx| {
                this.chrome_key_activity(cx);
                // 输入框里的 Enter：真壳有两处提交，都在 onkeydown 上。
                //  - `bindStudyAskForm`（ui.js:1476）：Enter 且非 Shift、非输入法组合 → 提问
                //  - 逐句练习（ui.js:994）：Enter → 检查
                // 组合输入期间的 Enter 归输入法（`isComposing`），这里用 marked 区间判断。
                if ev.keystroke.key.as_str() == "enter" && this.ui.study().open {
                    let plain = !ev.keystroke.modifiers.shift && this.ui.field_marked().is_none();
                    if plain {
                        match (this.ui.study().view, this.ui.field_focus()) {
                            (
                                crate::state::ui::StudyView::Ask,
                                Some(crate::form::Field::AskInput),
                            ) => {
                                let q = this.ui.study_ai().ask.input.clone();
                                this.study_ask(&q, cx);
                                return;
                            }
                            (
                                crate::state::ui::StudyView::Practice,
                                Some(crate::form::Field::StudyAnswer),
                            ) => {
                                this.study_check_exercise(false, cx);
                                return;
                            }
                            _ => {}
                        }
                    }
                }
                if this.ui.page() == Page::Search && this.ui.focus().is_focused(window) {
                    return;
                }
                // 任何输入框拿到焦点时，普通快捷键让位给输入（只保留查找框的 Enter/Esc）
                if this.ui.field_focus().is_some() {
                    // 退格/删除/方向键/Home/End/Ctrl+A/C/X/V：gpui 不会把这些键送进输入框，
                    // 这里按当前字段选区自己改文本。
                    if this.field_key_edit(ev, window, cx) {
                        cx.notify();
                        return;
                    }
                    if this.ui.field_focus() == Some(crate::form::Field::FindQ) {
                        match ev.keystroke.key.as_str() {
                            "enter" => {
                                let dir = if ev.keystroke.modifiers.shift { -1 } else { 1 };
                                this.find_step(dir, true, cx);
                            }
                            "escape" => this.find_close(cx),
                            _ => {}
                        }
                    } else if this.ui.field_focus() == Some(crate::form::Field::SpeakerRename) {
                        match ev.keystroke.key.as_str() {
                            "enter"
                                if !ev.keystroke.modifiers.shift
                                    && this.ui.field_marked().is_none() =>
                            {
                                this.speaker_rename_commit(cx);
                            }
                            "escape" => this.speaker_rename_cancel(cx),
                            _ => {}
                        }
                    } else if this.ui.field_focus() == Some(crate::form::Field::AskQ)
                        && ev.keystroke.key.as_str() == "enter"
                    {
                        // 问答框里按 Enter = 直接让 AI 作答（空问题内部会 toast 提示）
                        if !ev.keystroke.modifiers.shift && this.ui.field_marked().is_none() {
                            this.ask_ai(cx);
                        }
                    } else if matches!(
                        this.ui.field_focus(),
                        Some(crate::form::Field::RuleName) | Some(crate::form::Field::GroupName)
                    ) {
                        match ev.keystroke.key.as_str() {
                            "enter"
                                if !ev.keystroke.modifiers.shift
                                    && this.ui.field_marked().is_none() =>
                            {
                                if this.ui.field_focus() == Some(crate::form::Field::RuleName) {
                                    this.rule_rename_commit(cx);
                                } else {
                                    this.group_rename_commit(cx);
                                }
                            }
                            "escape" => {
                                if this.ui.field_focus() == Some(crate::form::Field::RuleName) {
                                    this.rule_rename_cancel(cx);
                                } else {
                                    this.group_rename_cancel(cx);
                                }
                            }
                            _ => {}
                        }
                    } else if this.ui.field_focus() == Some(crate::form::Field::RadioQ)
                        && ev.keystroke.key.as_str() == "enter"
                    {
                        let q = this.library.radio_q().trim().to_string();
                        if !q.is_empty() {
                            let url = crate::feed::radio_search_url(&q);
                            this.radio_load(format!("q:{q}"), url, cx);
                            *this.ui.radio_tab_mut() = crate::feed::RADIO_TAB_SEARCH;
                            *this.ui.radio_show_mut() = 48;
                            cx.notify();
                        }
                    } else if this.ui.field_focus() == Some(crate::form::Field::AudioQ)
                        && ev.keystroke.key.as_str() == "enter"
                    {
                        this.audio_start_search(cx);
                    } else if this.ui.field_focus() == Some(crate::form::Field::DiscQ)
                        && ev.keystroke.key.as_str() == "enter"
                    {
                        // 在线搜索：Enter 等同点「搜索」
                        if !ev.keystroke.modifiers.shift && this.ui.field_marked().is_none() {
                            this.disc_online_search(cx);
                        }
                    } else if this.ui.field_focus() == Some(crate::form::Field::SearchQ) {
                        match ev.keystroke.key.as_str() {
                            "enter"
                                if !ev.keystroke.modifiers.shift
                                    && this.ui.field_marked().is_none() =>
                            {
                                this.search_commit(cx);
                            }
                            "escape" => {
                                if this.ui.query().is_empty() {
                                    // 退出输入态，单键快捷键恢复
                                    *this.ui.field_focus_mut() = None;
                                    let keys = this.ui.keys().clone();
                                    window.focus(&keys, cx);
                                    cx.notify();
                                } else {
                                    this.ui.query_mut().clear();
                                    *this.ui.field_sel_mut() = (0, 0);
                                    *this.ui.field_anchor_mut() = 0;
                                    cx.notify();
                                }
                            }
                            _ => {}
                        }
                    }
                    return;
                }
                // 弹层/浮层打开时，单键快捷键全部让位，只放行 Esc 去关层。
                let modal_open = this.ui.sheet().is_some()
                    || this.ui.confirm().is_some()
                    || this.ui.quote_card().is_some()
                    || this.ui.study().open
                    || this.ui.word().is_some()
                    || this.ui.wallpaper_open()
                    || this.ui.theme_pop_open()
                    || this.ui.podcast_detail().is_some()
                    || this.ui.ep_more_menu().is_some()
                    || this.ui.show_speed_menu().is_some()
                    || this.ui.sel_menu().is_some()
                    || this.ui.sel_rect().is_some()
                    || this.ui.excerpt_clear_ask();
                if modal_open && ev.keystroke.key.as_str() != "escape" {
                    return;
                }
                let key_l = ev.keystroke.key.to_lowercase();
                let nav_mods = &ev.keystroke.modifiers;
                let plain_nav =
                    !nav_mods.control && !nav_mods.alt && !nav_mods.platform && !nav_mods.function;
                // 海报墙首页：方向键走真壳 `moveWallCursor`（选邻格 + 居中），Enter 进节目页；
                // 不再抢去当播放器的 ±15/30s 或逐句跳转。有浮层/壁纸/封面舞台时让位。
                // 带 Ctrl/Alt/Win 的组合键不抢（对齐 Folia Lattice 的 alt/ctrl/meta 守卫）。
                if plain_nav
                    && this.prefs.pack().poster()
                    && this.ui.page() == Page::Home
                    && !this.ui.player_open()
                    && !this.ui.immersive()
                    && !this.ui.wallpaper_open()
                    && this.ui.poster_cover_stage().is_none()
                    && !this.ui.study().open
                    && this.ui.word().is_none()
                {
                    if matches!(key_l.as_str(), "left" | "right" | "up" | "down") {
                        if this.poster_cursor_move(&key_l, window, cx) {
                            return;
                        }
                    } else if key_l == "enter" && this.poster_cursor_enter(cx) {
                        return;
                    }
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
                    "/" => this.find_open(cx),
                    "up" | "[" => this.jump_cue(-1, cx),
                    "down" | "]" => this.jump_cue(1, cx),
                    "m" | "M" => this.toggle_mute_toast(cx),
                    "s" | "S" => {
                        if this.ui.study().open {
                            this.study_close(cx);
                        } else {
                            this.study_open(None, cx);
                        }
                    }
                    "n" | "N" => this.step_episode(1, cx),
                    "p" | "P" => this.step_episode(-1, cx),
                    "k" | "K" => this.jump_cue(-1, cx),
                    "j" | "J" => this.jump_cue(1, cx),
                    _ if matches!(key_l.as_str(), "up" | "down") => {
                        this.jump_cue(if key_l == "up" { -1 } else { 1 }, cx);
                    }
                    "escape" => {
                        // 查找栏优先：Esc 先收查找
                        if this.ui.find_open() {
                            this.find_close(cx);
                        // 全屏壁纸：先收样式面板，再退出壁纸（真壳 Esc 关面板，fullscreenchange 兜底退出）
                        } else if this.ui.wallpaper_open() {
                            if this.ui.wp_style_open() {
                                *this.ui.wp_style_open_mut() = false;
                                cx.notify();
                            } else {
                                this.wallpaper_exit(window, cx);
                            }
                        } else if this.ui.poster_cover_stage().is_some() {
                            this.poster_stage_close(cx);
                        } else if this.ui.poster_peek().is_some() {
                            // 真壳 Esc：collapseTiles() + clearWallCursor()，收起走 420ms 反向飞行
                            this.poster_peek_collapse(window, cx);
                            *this.ui.poster_cursor_mut() = None;
                            cx.notify();
                        } else if this.ui.poster_cursor().is_some() {
                            *this.ui.poster_cursor_mut() = None;
                            cx.notify();
                        } else if this.ui.quote_card().is_some() {
                            this.quote_card_close(cx);
                        } else if this.ui.excerpt_clear_ask() {
                            *this.ui.excerpt_clear_ask_mut() = false;
                            cx.notify();
                        } else if this.ui.study().open {
                            this.study_close(cx);
                        } else if this.ui.word().is_some() {
                            this.word_close(cx);
                        } else {
                            // 下拉/更多菜单与浮层谁在就关谁；都要 take 掉，不能写成 `||` 短路
                            let mut menu = false;
                            if this.ui.theme_pop_open() {
                                *this.ui.theme_pop_open_mut() = false;
                                this.poster_top_hide(cx);
                                menu = true;
                            }
                            if this.ui.sel_menu_mut().take().is_some() {
                                menu = true;
                            }
                            if this.ui.sel_rect_mut().take().is_some() {
                                menu = true;
                            }
                            if this.ui.show_speed_menu_mut().take().is_some() {
                                menu = true;
                            }
                            if this.ui.ep_more_menu_mut().take().is_some() {
                                menu = true;
                            }
                            let sheet = this.ui.sheet_mut().take().is_some();
                            if menu || sheet {
                                cx.notify();
                            } else if this.ui.player_open() {
                                *this.ui.player_open_mut() = false;
                                cx.notify();
                            } else if this.ui.immersive() {
                                // 真壳 Esc：面板都关掉之后退出沉浸阅读
                                this.set_immersive(false, cx);
                            }
                        }
                    }
                    _ => {}
                }
            }));

        // 播控台的播放页是独立一屏：真壳 body.player-open 会把通道条 / 顶栏 / 侧栏一起让位，
        // 只留 44 顶部条 + 逐句稿 + 95 dock（几何实测见 reader_full 的注释）。
        if self.prefs.kind() == Kind::Console && !p.pack.poster() && self.ui.page() == Page::Reader
        {
            // 真壳 player-open 时通道条仍然在（它在 .app 之外），下面再压一条 44 的阅读器条
            root = root.child(self.console_strip(&p, vw, cx));
            let reader = div()
                .w_full()
                .min_w_0()
                // 这一层必须是 flex 容器：`reader_full` 自己是 `flex_1` 的列，
                // 父级不带 `.flex()` 时 flex_1 失效、按内容撑高，贴底 dock 会被推出视口。
                .flex()
                .flex_col()
                .flex_1()
                .min_h_0()
                .child(self.reader_full(&p, window, cx))
                .with_animation(
                    ("reader-in", self.ui.page_gen()),
                    Animation::new(crate::motion::anim_dur(220))
                        .with_easing(gpui::ease_out_quint()),
                    |el, t| el.opacity(t).relative().top(px(10.0 * (1.0 - t))),
                );
            root = root.child(reader);
            if let Some(live) = self.live_bar_layer(&p, cx) {
                root = root.child(live);
            }
            if let Some(clip) = self.clip_now_layer(&p, cx) {
                root = root.child(clip);
            }
            if self.ui.sheet().is_some() || self.ui.sheet_closing().is_some() {
                root = root.child(self.sheet_overlay(&p, vw, cx));
            }
            // 查词面板是 position:fixed，挂窗口根（不能挂阅读页内部）
            root = root.child(self.word_panel_layer(&p, cx));
            // AI 学英语浮层同样是 position:fixed（真壳 .study-sheet）
            root = root.child(self.study_sheet_layer(&p, cx));
            // 金句卡预览是最上层（真壳 #quoteCardWrap，全屏遮罩），盖住学英语浮层
            root = root.child(self.quote_card_layer(&p, cx));
            if self.ui.immersive() {
                root = root.child(self.coverframe_layer(&p, vw, cx));
            }
            if self.ui.wallpaper_open() {
                root = root.child(self.wallpaper_layer(&p, window, cx));
            }
            if let Some(bar) = self.find_bar_layer(&p, vw, cx) {
                root = root.child(bar);
            }
            if let Some(toast) = self.toast_layer(&p, cx) {
                root = root.child(toast);
            }
            return root;
        }

        // 玻璃包的背景光晕垫在侧栏 / 主区之下（先挂 absolute 底光，再挂内容）
        if p.pack.island() && !eink {
            root = root.child(self.glass_backdrop(&p, vw, vh));
        }
        if p.skeleton.is_some() && !eink {
            if let Some(bg) = self.theme_backdrop(&p) {
                root = root.child(bg);
            }
            if let Some(fx) = self.theme_effects_layer(&p, vw, vh) {
                root = root.child(fx);
            }
        }
        if p.pack == crate::theme::Pack::MonoTech && !eink {
            // 真壳 mono-tech `body`：28px 白 2.8% 方格纸底（横向 100%/28px、纵向 28px/100%）。
            let mut grid = div()
                .absolute()
                .top_0()
                .left_0()
                .size_full()
                .overflow_hidden();
            let line = crate::theme::tokens::fixed_rgba_ffffff07();
            let mut x = 0.;
            while x < vw {
                grid = grid.child(
                    div()
                        .absolute()
                        .left(px(x))
                        .top_0()
                        .w(px(1.))
                        .h_full()
                        .bg(line),
                );
                x += 28.;
            }
            let mut y = 0.;
            while y < vh {
                grid = grid.child(
                    div()
                        .absolute()
                        .top(px(y))
                        .left_0()
                        .h(px(1.))
                        .w_full()
                        .bg(line),
                );
                y += 28.;
            }
            root = root.child(grid);
        }
        // 海报墙主题（ct-pack-folia-poster）：满幅内容 + 浮在左缘的图标栏 + 顶部居中搜索药丸
        // + 底部药丸 / 悬停展开 dock；没有常规 topbar、没有宽文字侧栏、没有流内 mini_player。
        if p.pack.poster() {
            let page_now = self.ui.page();
            // 海报墙只有一种底：暗房黑 #070708。不叠环境光、不给阅读页另开暖黑；
            // 层级靠压暗（scrim）与满幅封面承担，不靠彩色氛围光。
            if page_now == Page::Reader {
                root = root.child(
                    div()
                        .absolute()
                        .top(px(0.))
                        .left(px(0.))
                        .size_full()
                        .bg(crate::theme::tokens::fixed_rgb_070708()),
                );
            }
            let page_slot = self.page_slot_el(self.ui.page(), &p, cx);
            let body = self.page_body(&p, window, cx);
            let body = div().w_full().min_w_0().child(body).with_animation(
                ("page-in", self.ui.page_gen()),
                Animation::new(crate::motion::anim_dur(340)).with_easing(gpui::ease_out_quint()),
                |el, t| el.opacity(t),
            );
            let mut body_col = div().flex().w_full().min_w_0().flex_none().flex_col();
            if let Some(slot) = page_slot {
                body_col = body_col.child(slot);
            }
            let scroller = div()
                .id("scroller")
                .flex_1()
                .min_h_0()
                .overflow_y_scroll()
                .track_scroll(self.ui.scroll())
                .flex()
                .flex_col()
                .items_stretch()
                .child(body_col.child(body));
            let main = div()
                .flex()
                .flex_col()
                .flex_1()
                .w_full()
                .min_w_0()
                .min_h_0()
                .overflow_hidden()
                .child(scroller);
            let mut main_el = main.into_any_element();
            if page_now == Page::Reader {
                // 真壳 `.reader{transition:left/right 240ms var(--ease)}`：
                // 左右侧栏开合时正文让位跟着滑，而不是瞬间跳。
                let srev = self.ui.reader_series_anim();
                let sopen = self.ui.reader_series_open();
                let s_inset = sopen && vw > 1080.;
                if srev > 0 {
                    main_el = div()
                        .flex()
                        .flex_col()
                        .flex_1()
                        .w_full()
                        .min_w_0()
                        .min_h_0()
                        .overflow_hidden()
                        .child(main_el)
                        .with_animation(
                            ("poster-reader-left", srev),
                            Animation::new(crate::motion::anim_dur(240))
                                .with_easing(gpui::ease_out_quint()),
                            move |el, t| {
                                let w = if s_inset { 220. * t } else { 220. * (1. - t) };
                                el.pl(px(w))
                            },
                        )
                        .into_any_element();
                } else if s_inset {
                    main_el = div()
                        .flex()
                        .flex_col()
                        .flex_1()
                        .w_full()
                        .min_w_0()
                        .min_h_0()
                        .overflow_hidden()
                        .pl(px(220.))
                        .child(main_el)
                        .into_any_element();
                }
                let nrev = self.ui.reader_notes_anim();
                let nopen = self.ui.reader_notes_open();
                let n_inset = nopen && vw > 1080.;
                if nrev > 0 {
                    main_el = div()
                        .flex()
                        .flex_col()
                        .flex_1()
                        .w_full()
                        .min_w_0()
                        .min_h_0()
                        .overflow_hidden()
                        .child(main_el)
                        .with_animation(
                            ("poster-reader-right", nrev),
                            Animation::new(crate::motion::anim_dur(240))
                                .with_easing(gpui::ease_out_quint()),
                            move |el, t| {
                                let w = if n_inset { 250. * t } else { 250. * (1. - t) };
                                el.pr(px(w))
                            },
                        )
                        .into_any_element();
                } else if n_inset {
                    main_el = div()
                        .flex()
                        .flex_col()
                        .flex_1()
                        .w_full()
                        .min_w_0()
                        .min_h_0()
                        .overflow_hidden()
                        .pr(px(250.))
                        .child(main_el)
                        .into_any_element();
                }
            }
            root = root.child(main_el);
            let chrome_on = page_now != Page::Reader && !self.ui.player_open();
            let ci = self.ui.chrome_idle();
            if chrome_on && self.prefs.sidebar() {
                let side = self.poster_sidebar(&p, cx);
                // 真壳 `.sidebar.is-idle`：translate(-140%,-50%) 220ms cubic-bezier(.22,.61,.36,1)
                // + opacity 180ms。侧栏常驻 occlude：展开时空白/缝隙不能穿透点到下面的海报墙瓦片；
                // 收起后整条已移到 x<0 屏外，也不会误挡左缘。
                let hide = ci.nav_hide;
                let opacity = (1. - (hide * 220. / 180.).min(1.)).clamp(0., 1.);
                root = root.child(
                    div()
                        .absolute()
                        .left(px(14. - 61.6 * hide))
                        .top(px(0.))
                        .bottom(px(0.))
                        .w(px(44.))
                        .flex()
                        .items_center()
                        .opacity(opacity)
                        .occlude()
                        .child(side),
                );
                // 左缘轨道提示条 rail-hint：仅首页侧栏收起时显示（opacity .78/180ms）。
                if page_now == Page::Home && ci.rail_alpha > 0.001 {
                    root = root.child(
                        div()
                            .absolute()
                            .left(px(0.))
                            .top(px(vh / 2. - 40.))
                            .w(px(8.))
                            .h(px(80.))
                            .border_1()
                            .border_l_0()
                            .border_color(crate::theme::tokens::fixed_rgba_ffffff1a())
                            .bg(crate::theme::tokens::fixed_rgba_121214d1())
                            .rounded_r(px(14.))
                            .shadow(vec![gpui::BoxShadow {
                                color: crate::theme::tokens::black_80().into(),
                                offset: gpui::point(px(8.), px(0.)),
                                blur_radius: px(26.),
                                spread_radius: px(-10.),
                                inset: false,
                            }])
                            .opacity(0.78 * ci.rail_alpha),
                    );
                }
            }
            if chrome_on && page_now == Page::Home {
                root = root.child(self.poster_search_pill(&p, vw, cx));
            }
            if page_now == Page::Reader && !self.ui.player_open() && !self.ui.immersive() {
                // 精听四步浮层：挂在根层、顶栏下方，不跟着 #scroller 滚走；
                // 先于左右侧栏挂载，侧栏打开时盖在它上面。
                root = root.child(self.intensive_float_layer(&p, vw, cx));
                root = root.child(self.poster_series_rail(&p, vw, cx));
                root = root.child(self.poster_notes_rail(&p, vw, cx));
            }
            if chrome_on {
                root = root.child(self.poster_topbar(&p, window.is_maximized(), cx));
            }
            if page_now == Page::Reader && !self.ui.player_open() && !self.ui.immersive() {
                root = root.child(self.poster_reader_top(&p, vw, window.is_maximized(), cx));
            }
            if !self.ui.player_open() && !self.ui.immersive() {
                root = root.child(self.poster_dock(&p, vw, cx));
            }
            // AES-10：dock 展开时收起「正在播放」胶囊 —— 同一时刻只留一个播放体，
            // 否则右下角同时存在展开 dock 与定位胶囊两个悬浮播放体。
            if chrome_on
                && page_now == Page::Home
                && !self.library.live()
                && self.current_episode().is_some()
                && self.poster_has_playing_tile()
                && !self.ui.poster_dock_open()
            {
                root = root.child(self.poster_locate_btn(&p, cx));
            }
            if self.ui.theme_pop_open() || self.ui.theme_pop_closing().is_some() {
                root = root.child(self.theme_picker_layer(&p, vw, cx));
            }
            if let Some(live) = self.live_bar_layer(&p, cx) {
                root = root.child(live);
            }
            if let Some(clip) = self.clip_now_layer(&p, cx) {
                root = root.child(clip);
            }
            if self.ui.player_open() || self.ui.player_closing().is_some() {
                root = root.child(self.player_layer(&p, window, cx, true));
            }
            if self.ui.sheet().is_some() || self.ui.sheet_closing().is_some() {
                root = root.child(self.sheet_overlay(&p, vw, cx));
            }
            root = root.child(self.word_panel_layer(&p, cx));
            root = root.child(self.study_sheet_layer(&p, cx));
            root = root.child(self.quote_card_layer(&p, cx));
            if let Some(ask) = self.excerpt_clear_layer(&p, cx) {
                root = root.child(ask);
            }
            if let Some(overlay) = self.plugin_overlay_layer(&p, cx) {
                root = root.child(overlay);
            }
            if let Some(confirm) = self.confirm_layer(&p, cx) {
                root = root.child(confirm);
            }
            if self.ui.immersive() {
                root = root.child(self.coverframe_layer(&p, vw, cx));
            }
            if self.ui.wallpaper_open() {
                root = root.child(self.wallpaper_layer(&p, window, cx));
            }
            if let Some(stage) =
                self.poster_cover_stage_layer(&p, vw, window.viewport_size().height.as_f32(), cx)
            {
                root = root.child(stage);
            }
            if let Some(bar) = self.find_bar_layer(&p, vw, cx) {
                root = root.child(bar);
            }
            if let Some(toast) = self.toast_layer(&p, cx) {
                root = root.child(toast);
            }
            return root;
        }

        // reader 是 `.app` 之外的整屏层（真壳 base.html 533 行起）：
        // 真壳 body:not(.player-open) .reader 直接 display:none，
        // 所以 desktop 的「打开播放页」等价于 Page::Reader 本身就是整屏阅读器：
        // console 走自己的通道条分支；海报墙走满幅阅读器；其余主题统一走这里
        // （顶栏让位、左右 rail、880 居中 dock）。
        let generic_full_reader = self.ui.page() == Page::Reader
            && !self.ui.immersive()
            && p.kind != Kind::Console
            && !p.pack.poster();
        let surv_reader = (p.pack == crate::theme::Pack::Surveillance
            && self.ui.page() == Page::Reader
            && !self.ui.immersive())
            || generic_full_reader;
        let surv_series_open = self.ui.reader_series_open();
        let surv_notes_open = self.ui.reader_notes_open();
        // 真壳 `@media(max-width:1080px)`：阅读侧栏改为浮层，正文不再让出 220/250 宽度。
        let surv_inset = surv_reader && vw > 1080.;
        if top_shell {
            if p.skeleton.is_some() {
                root = root.child(self.top_nav(&p, vw, cx));
            } else {
                root = root.child(self.console_strip(&p, vw, cx));
            }
        } else if self.prefs.sidebar() && !surv_reader {
            let bar = self.sidebar(&p, cx);
            if p.pack.island() {
                // 浮岛侧栏：外层留 12px 边，岛自己圆角
                root = root.child(
                    div()
                        .flex()
                        .flex_col()
                        .h_full()
                        .py(px(14.))
                        .pl(px(14.))
                        .child(bar),
                );
            } else {
                root = root.child(bar);
            }
        }

        // 主题包纹理（CRT 扫描线 / 荫罩 / 刷新带 / 机位框）盖在整棵树上，不吃事件
        if p.pack.crt() && !eink {
            root = root.child(self.crt_layer(&p));
        }

        let mut main = div()
            .flex()
            .flex_col()
            .flex_1()
            .min_w_0()
            .min_h_0()
            .overflow_hidden()
            .when(surv_inset && surv_series_open, |d| d.pl(px(220.)))
            .when(surv_inset && surv_notes_open, |d| d.pr(px(250.)))
            .when(!surv_reader, |d| d.child(self.topbar(&p, window, cx)));
        let surv_reader_el = if surv_reader {
            Some(self.reader_full(&p, window, cx))
        } else {
            None
        };
        if surv_reader_el.is_none() {
            let page_slot = self.page_slot_el(self.ui.page(), &p, cx);
            let body = self.page_body(&p, window, cx);
            // 换页时整页淡入 + 上移 8px（180ms）。GPUI 的帧由动画驱动，帧率只在这段窗口内抬升；
            // 静置时时钟不再无脑 10Hz 重绘（见 app/video.rs start_clock）。
            // page_body 是 AnyElement（没有样式方法），所以外面包一层同宽的 div 做动画载体。
            let body = div().w_full().min_w_0().child(body).with_animation(
                ("page-in", self.ui.page_gen()),
                Animation::new(crate::motion::anim_dur(180)).with_easing(gpui::ease_out_quint()),
                |el, t| el.opacity(t).relative().top(px(8.0 * (1.0 - t))),
            );
            let scroller = div()
                .id("scroller")
                .flex_1()
                .min_h_0()
                .overflow_y_scroll()
                .track_scroll(self.ui.scroll())
                .flex()
                .flex_col()
                .items_stretch()
                .child(
                    div()
                        // 真壳 `.page{padding:26px 0 100px}`；console 由页面自带 26，
                        // 海报墙保留其满幅视觉的 30 留白。
                        .h(px(if self.prefs.kind() == Kind::Console {
                            0.
                        } else if p.pack.poster() {
                            30.
                        } else {
                            26.
                        }))
                        .flex_none(),
                )
                .child({
                    let mut col = div().flex().w_full().min_w_0().flex_none().flex_col();
                    if let Some(slot) = page_slot {
                        col = col.child(slot);
                    }
                    col.child(div().flex().w_full().min_w_0().flex_none().child(body))
                })
                // 悬浮迷你播放器压在右下：末尾留出与它等高的空白，最后几行才能滚到它上方点得到。
                .when(mini_wanted && !p.pack.poster(), |d| {
                    d.child(div().flex_none().h(px(76.)))
                })
                // 播控台的贴底全宽 dock 会盖住最后一段内容，官方靠 --bottom 留白
                .when(self.prefs.kind() == Kind::Console, |d| d.pb(px(0.)));
            main = main.child(scroller);
        } else if let Some(el) = surv_reader_el {
            main = main.child(el);
        }
        let custom_non_dock = p
            .skeleton
            .is_some_and(|s| s.player != mt_core::theme::PlayerArchetype::Dock);
        if self.current_episode().is_some()
            && let Some(footer_slot) = self.plugin_slot("player.footer", &p, cx)
        {
            main = main.child(div().px(px(14.)).pb(px(4.)).child(footer_slot));
        }
        if !self.ui.player_open()
            && !self.ui.immersive()
            && (self.ui.page() != Page::Reader || custom_non_dock)
        {
            main = main.child(self.mini_player(&p, cx));
        }
        if self.ui.page() == Page::Reader
            && !self.ui.player_open()
            && !self.ui.immersive()
            && !surv_reader
        {
            // 浮岛侧栏要让出 rail_w（液态玻璃 276 / Glass2 238），底栏不压侧栏底部按钮。
            let left = if self.prefs.sidebar() {
                if p.pack.island() {
                    crate::layout::rail_w(p.pack)
                } else {
                    220.
                }
            } else {
                0.
            };
            let w = window.viewport_size().width.as_f32();
            root = root.child(self.reader_bar(&p, left, w, cx));
        }
        root = root.child(main);
        if surv_reader {
            root = root.child(self.poster_series_rail(&p, vw, cx));
            root = root.child(self.poster_notes_rail(&p, vw, cx));
        }
        if self.ui.theme_pop_open() || self.ui.theme_pop_closing().is_some() {
            root = root.child(self.theme_picker_layer(&p, vw, cx));
        }
        if let Some(live) = self.live_bar_layer(&p, cx) {
            root = root.child(live);
        }
        if let Some(clip) = self.clip_now_layer(&p, cx) {
            root = root.child(clip);
        }

        // 整屏阅读器的底 dock 由 player_overlay 提供；没有当前集时不叠，露出读者的空态。
        let reader_overlay = surv_reader && self.current_episode().is_some() && !custom_non_dock;
        if self.ui.player_open() || reader_overlay {
            root = root.child(self.player_layer(
                &p,
                window,
                cx,
                !self.ui.player_open() && !surv_reader,
            ));
        } else if self.ui.player_closing().is_some() {
            root = root.child(self.player_layer(&p, window, cx, true));
        }
        if self.ui.sheet().is_some() || self.ui.sheet_closing().is_some() {
            root = root.child(self.sheet_overlay(&p, vw, cx));
        }
        // 阅读页的查词面板（position:fixed 语义，挂在窗口根）
        root = root.child(self.word_panel_layer(&p, cx));
        // AI 学英语浮层（任何页面都能开，真壳是全局 fixed 面板）
        root = root.child(self.study_sheet_layer(&p, cx));
        // 金句卡预览（真壳 #quoteCardWrap）同样全局，且压在最上
        root = root.child(self.quote_card_layer(&p, cx));
        // 摘录本「清空全部？」确认层（真壳走 confirm()，这里画同语义卡片）
        if let Some(ask) = self.excerpt_clear_layer(&p, cx) {
            root = root.child(ask);
        }
        if let Some(overlay) = self.plugin_overlay_layer(&p, cx) {
            root = root.child(overlay);
        }
        if let Some(confirm) = self.confirm_layer(&p, cx) {
            root = root.child(confirm);
        }
        if self.ui.immersive() {
            root = root.child(self.coverframe_layer(&p, vw, cx));
        }
        // 全屏壁纸模式（真壳 body.wallpaper-mode 的 #wallpaper 全屏层）：盖在整棵树上，toast 之下
        if self.ui.wallpaper_open() {
            root = root.child(self.wallpaper_layer(&p, window, cx));
        }
        if let Some(bar) = self.find_bar_layer(&p, vw, cx) {
            root = root.child(bar);
        }
        if let Some(toast) = self.toast_layer(&p, cx) {
            root = root.child(toast);
        }
        // MYT_LOG=debug 下能直接看到「哪一页构树超过 3ms」：排查卡顿时先看这里。
        root
    }
}

/// 一帧构树耗时：`Drop` 里结算，任何提前 `return` 都不会漏。
struct BuildTimer {
    page: crate::app::Page,
    t0: std::time::Instant,
    always: bool,
}

impl AppState {
    /// 把 Motion 的「立刻重绘」回调绑到当前窗口（每个 Entity 只绑一次）。
    /// 回调只负责 notify；是否拉起 16ms 驱动循环由 `animating` 决定，
    /// 这样 hover_wash 的原生 spring 只重绘一帧就交给 GPUI 自己插帧。
    pub(crate) fn ensure_motion_waker(&mut self, cx: &mut Context<Self>) {
        let id = cx.entity_id();
        let motion = self.rt.motion().clone();
        if motion.has_waker(id) {
            return;
        }
        let weak = cx.entity().downgrade();
        motion.bind_waker(
            id,
            std::sync::Arc::new(move |app: &mut gpui::App| {
                let _ = weak.update(app, |this, cx| {
                    cx.notify();
                    if this.rt.motion().animating() {
                        this.drive_hover(cx);
                    }
                });
            }),
        );
    }

    /// 表驱动 hover_fade（描边/字色/图标色）的 16ms 驱动：不再依赖主 tick 的节奏，
    /// 从 hover 发生的第一帧就跑到收敛（约 180ms），不把播放中的 33ms 心跳当上限。
    pub(crate) fn drive_hover(&mut self, cx: &mut Context<Self>) {
        let motion = self.rt.motion().clone();
        if !motion.claim_driver() {
            return;
        }
        cx.spawn(async move |_this, cx| {
            loop {
                cx.background_executor()
                    .timer(std::time::Duration::from_millis(16))
                    .await;
                let moving = cx.update(|app: &mut gpui::App| {
                    let moving = motion.advance(0.016);
                    motion.wake(app);
                    moving
                });
                if !moving {
                    motion.release_driver();
                    // 收尾瞬间如果又有新的 hover 进入 active，继续下一轮，别把它漏在 0.0。
                    if motion.animating() && motion.claim_driver() {
                        continue;
                    }
                    break;
                }
            }
        })
        .detach();
    }
}

impl BuildTimer {
    fn new(page: crate::app::Page) -> Self {
        Self {
            page,
            t0: std::time::Instant::now(),
            always: crate::probe::on("MYT_PROF"),
        }
    }
}

impl Drop for BuildTimer {
    fn drop(&mut self) {
        let us = self.t0.elapsed().as_micros();
        static FIRST_BUILD: std::sync::atomic::AtomicBool =
            std::sync::atomic::AtomicBool::new(true);
        if FIRST_BUILD.swap(false, std::sync::atomic::Ordering::Relaxed) {
            crate::log::boot(&format!("first_build_us={us}"));
            crate::log::boot("first_render_built");
        }
        if self.always || us > 3000 {
            crate::log_debug!("render", "{:?} build {}us", self.page, us);
        }
    }
}
