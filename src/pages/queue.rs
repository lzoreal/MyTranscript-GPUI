//! 播放队列：拖动排序与位置换算。

use super::*;
use crate::app::{episode_date, short};
use crate::data::clock;
use crate::icons;
use crate::ui::{self};
use gpui::AppContext;

impl AppState {
    pub(super) fn page_queue(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        let queue = self.library.queue().clone();
        let current = self.library.current();
        let _total: u32 = queue.iter().map(|e| e.seconds).sum();
        let sub = if queue.is_empty() {
            "按加入顺序依次播放。".to_string()
        } else {
            format!("{} 集待播", queue.len())
        };
        let head = ui::page_head(
            p,
            "UP NEXT",
            "播放队列",
            &sub,
            ui::pill_button(self.rt.motion(), p, "清空队列", false)
                .id("clear-q")
                .on_click(cx.listener(|this, _, _, cx| {
                    this.request_confirm(crate::state::ui::ConfirmAction::ClearQueue, cx);
                })),
        );

        let mut list = div().flex().flex_col();
        if queue.is_empty() && p.kind != crate::theme::Kind::Console && !p.pack.poster() {
            list = list.child(empty_card(p, "队列是空的：在单集页点「加入队列」。"));
        }
        for (i, ep) in queue.iter().enumerate() {
            let id = ep.id.clone();
            let remove_id = id.clone();
            let row_remove_id = id.clone();
            let is_current = i == current;
            let stale = self.show_by_slug(&ep.slug).is_none();
            let drag_label = format!("第 {} 集 · {}", i + 1, short(&ep.title, 22));
            let drop_to = i;
            // 真壳 `.ep-row`：padding 12 0（min-height 64）、序号 25、封面 44、副标 11 原样节目名
            list = list.child(
                div()
                    .id(format!("qrow-{}", id))
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .py(px(12.))
                    .when(i > 0, |d| d.border_t_1().border_color(p.line))
                    .relative()
                    .cursor_pointer()
                    .when(is_current, |el| el.bg(p.wash()))
                    .when(stale, |el| el.opacity(0.62))
                    .child(self.rt.motion().hover_wash(
                        format!("qrow-{}", id),
                        gpui::Hsla::from(p.wash()),
                        px(0.),
                    ))
                    .on_drop::<usize>(cx.listener(move |this, src: &usize, _, cx| {
                        this.move_queue_item(*src, drop_to, cx);
                    }))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.play_index(i, cx);
                    }))
                    .on_mouse_down(
                        gpui::MouseButton::Right,
                        cx.listener(move |this, _, _, cx| {
                            cx.stop_propagation();
                            this.remove_queue_episode(&row_remove_id, cx);
                        }),
                    )
                    .child(
                        div()
                            .w(px(25.))
                            .flex_none()
                            .font_family("Consolas")
                            .text_size(px(10.))
                            .text_color(if is_current { p.accent } else { p.dim })
                            .child(format!("{:02}", i + 1)),
                    )
                    .child(
                        div()
                            .size(px(44.))
                            .flex_none()
                            .rounded(p.r(4.))
                            .overflow_hidden()
                            .child(ui::cover(
                                self.rt.art(),
                                ui::initial_of(&ep.show),
                                44.,
                                &ep.slug,
                                4.,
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
                                    .font_family(p.font())
                                    .text_size(px(12.5))
                                    .line_height(px(18.125))
                                    .font_weight(FontWeight::NORMAL)
                                    .text_color(p.ink)
                                    .overflow_hidden()
                                    .child(short(&ep.title, 60)),
                            )
                            .child(
                                div()
                                    .text_size(px(11.))
                                    .text_color(p.muted)
                                    .overflow_hidden()
                                    .child(format!(
                                        "{} · {}{}",
                                        ep.show,
                                        episode_date(ep),
                                        if stale { " · 节目已退订" } else { "" }
                                    )),
                            ),
                    )
                    .child(
                        div()
                            .flex_none()
                            .font_family("Consolas")
                            .text_size(px(11.))
                            .text_color(p.muted)
                            .whitespace_nowrap()
                            .child(clock(ep.seconds as f32)),
                    )
                    .child(
                        // 专用拖拽手柄：避免整行 pointer 让人以为只能点、拖不起来
                        div()
                            .id(format!("qgrip-{}", id))
                            .size(px(30.))
                            .flex_none()
                            .flex()
                            .items_center()
                            .justify_center()
                            .rounded(p.r(6.))
                            .text_size(px(16.))
                            .text_color(p.dim)
                            .cursor_grab()
                            .child("≡")
                            .tooltip(ui::tip("拖动重排队列"))
                            .on_drag(i, move |_v, _off, _window, cx| {
                                cx.new(|_| DragGhost::new(drag_label.clone()))
                            }),
                    )
                    .child(
                        div()
                            .id(format!("qx-{}", remove_id))
                            .size(px(32.))
                            .flex_none()
                            .flex()
                            .items_center()
                            .justify_center()
                            .rounded(p.r(4.))
                            .relative()
                            .cursor_pointer()
                            .child(self.rt.motion().hover_wash(
                                format!("qx-{}", remove_id),
                                gpui::Hsla::from(p.line2),
                                p.r(4.),
                            ))
                            .child(icons::icon("x", 13., p.muted))
                            .tooltip(ui::tip("从队列移除"))
                            .on_click(cx.listener(move |this, _, _, cx| {
                                this.remove_queue_episode(&remove_id, cx);
                            })),
                    ),
            );
        }
        // 智能规则：按条件自动挑单集入队 / 作为顺序队列播完后的自动续播来源
        let rules = self.library.rules().clone();
        let rule_edit = *self.ui.rule_edit();
        let mut rrows = div().flex().flex_col();
        for (i, r) in rules.iter().enumerate() {
            let hits = self.rule_hit_ids(r).len();
            let len_label = match (r.min_min, r.max_min) {
                (0, 0) => "时长:不限".to_string(),
                (0, mx) => format!("时长:≤{mx}分"),
                (mn, 0) => format!("时长:≥{mn}分"),
                (mn, mx) => format!("时长:{mn}–{mx}分"),
            };
            let days_label = if r.days == 0 {
                "时间:不限".to_string()
            } else {
                format!("时间:近{}天", r.days)
            };
            let auto_label = if r.auto_next {
                "自动续播·开"
            } else {
                "自动续播"
            };
            rrows = rrows.child(
                div()
                    .flex()
                    .flex_col()
                    .gap(px(6.))
                    .py(px(10.))
                    .when(i > 0, |d| d.border_t_1().border_color(p.line))
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(8.))
                            .child(
                                div()
                                    .flex()
                                    .flex_col()
                                    .flex_1()
                                    .min_w_0()
                                    .gap(px(2.))
                                    .child(
                                        div()
                                            .text_size(px(12.5))
                                            .text_color(p.ink)
                                            .child(format!("{} · 命中 {} 集", r.name, hits)),
                                    )
                                    .child(
                                        div()
                                            .text_size(px(10.5))
                                            .text_color(p.muted)
                                            .child(r.summary()),
                                    ),
                            )
                            .child(
                                ui::pill_button(self.rt.motion(), p, "排入队列", true)
                                    .id(("r-apply", i))
                                    .tooltip(ui::tip(
                                        "把命中且不在队列里的单集追加进队列，不打断当前播放",
                                    ))
                                    .on_click(
                                        cx.listener(move |this, _, _, cx| this.rule_apply(i, cx)),
                                    ),
                            )
                            .child(
                                div()
                                    .id(("r-rename", i))
                                    .size(px(26.))
                                    .flex()
                                    .items_center()
                                    .justify_center()
                                    .rounded(p.r(4.))
                                    .cursor_pointer()
                                    .text_color(p.dim)
                                    .child("✎")
                                    .tooltip(ui::tip("重命名规则"))
                                    .on_click(cx.listener(move |this, _, window, cx| {
                                        this.rule_begin_rename(i, window, cx)
                                    })),
                            )
                            .child(
                                div()
                                    .id(("r-del", i))
                                    .size(px(26.))
                                    .flex()
                                    .items_center()
                                    .justify_center()
                                    .rounded(p.r(4.))
                                    .cursor_pointer()
                                    .text_color(p.dim)
                                    .child("✕")
                                    .tooltip(ui::tip("删除规则"))
                                    .on_click(
                                        cx.listener(move |this, _, _, cx| this.rule_del(i, cx)),
                                    ),
                            ),
                    )
                    .children((rule_edit == Some(i)).then(|| {
                        div()
                            .flex()
                            .flex_wrap()
                            .items_center()
                            .gap(px(8.))
                            .child(self.input_row(
                                p,
                                crate::form::Field::RuleName,
                                "规则名",
                                "例如：通勤精选",
                                220.,
                                cx,
                            ))
                            .child(
                                ui::pill_button(self.rt.motion(), p, "保存", true)
                                    .id(("r-name-save", i))
                                    .on_click(
                                        cx.listener(|this, _, _, cx| this.rule_rename_commit(cx)),
                                    ),
                            )
                            .child(
                                ui::pill_button(self.rt.motion(), p, "取消", false)
                                    .id(("r-name-cancel", i))
                                    .on_click(
                                        cx.listener(|this, _, _, cx| this.rule_rename_cancel(cx)),
                                    ),
                            )
                    }))
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(6.))
                            .flex_wrap()
                            .child(
                                ui::chip(self.rt.motion(), p, &days_label, r.days > 0)
                                    .id(("r-days", i))
                                    .tooltip(ui::tip(
                                        "点击切换时间范围：不限 → 近 7 天 → 近 30 天 → 近 90 天",
                                    ))
                                    .on_click(cx.listener(move |this, _, _, cx| {
                                        this.rule_cycle_days(i, cx)
                                    })),
                            )
                            .child(
                                ui::chip(self.rt.motion(), p, &len_label, r.max_min > 0)
                                    .id(("r-len", i))
                                    .tooltip(ui::tip(
                                        "点击切换时长：不限 → 20 分钟内 → 20–60 分钟 → 60 分钟以上",
                                    ))
                                    .on_click(cx.listener(move |this, _, _, cx| {
                                        this.rule_cycle_len(i, cx)
                                    })),
                            )
                            .child(
                                ui::chip(
                                    self.rt.motion(),
                                    p,
                                    r.status.label(),
                                    r.status != crate::store::RuleStatus::Any,
                                )
                                .id(("r-status", i))
                                .tooltip(ui::tip("点击切换收听状态：不限 → 未听 → 在听 → 已听"))
                                .on_click(
                                    cx.listener(move |this, _, _, cx| {
                                        this.rule_cycle_status(i, cx)
                                    }),
                                ),
                            )
                            .child(
                                ui::chip(self.rt.motion(), p, r.sort.label(), false)
                                    .id(("r-sort", i))
                                    .tooltip(ui::tip(
                                        "点击切换排序：最新 → 最早 → 短集优先 → 长集优先",
                                    ))
                                    .on_click(cx.listener(move |this, _, _, cx| {
                                        this.rule_cycle_sort(i, cx)
                                    })),
                            )
                            .child(
                                ui::chip(self.rt.motion(), p, auto_label, r.auto_next)
                                    .id(("r-auto", i))
                                    .tooltip(ui::tip("开启后：队列播完自动用这条规则命中续播"))
                                    .on_click(cx.listener(move |this, _, _, cx| {
                                        this.rule_toggle_auto(i, cx)
                                    })),
                            ),
                    ),
            );
        }
        if rules.is_empty() {
            rrows = rrows.child(
                div()
                    .py(px(14.))
                    .text_size(px(11.5))
                    .text_color(p.muted)
                    .child("还没有智能规则。新建后可按未听/时长/时间/排序自动挑单集入队，开启「自动续播」还会在队列播完后自动接上。"),
            );
        }
        let rules_box = div().mt(px(14.)).child(
            card_shell(p, "智能规则", "").child(rrows).child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .pt(px(10.))
                    .border_t_1()
                    .border_color(p.line)
                    .child(
                        ui::pill_button(self.rt.motion(), p, "＋ 新建规则", false)
                            .id("r-add")
                            .on_click(cx.listener(|this, _, _, cx| this.rule_add(cx))),
                    ),
            ),
        );

        // —— 个人电台：从近 24 小时 / 7 天摘录挑 6–10 段拼一期，点条目直跳台 ——
        let radio_box = div()
            .when(p.pack.island(), |d| d.mt(px(14.)))
            .child({
            let segs = self.ui.radio_segs().clone();
            let label = self.ui.radio_label().clone();
            let mut rr = div().flex().flex_col();
            if segs.is_empty() {
                rr = rr.child(
                    div()
                        .py(px(12.))
                        .text_size(px(11.5))
                        .text_color(p.muted)
                        .child("从近 24 小时 / 7 天的摘录里挑 6–10 段拼成一期个人电台：先摘几句金句，再点下面按钮生成。"),
                );
            }
            for (i, s) in segs.iter().enumerate() {
                let text = short(&format!("{} · {}", s.show, s.text), 78);
                let stamp = crate::data::clock(s.t as f32);
                let dur = crate::data::clock((s.end - s.t).max(0.) as f32);
                let hkey = format!("radio-seg-{i}");
                let hkey2 = hkey.clone();
                rr = rr.child(
                    div()
                        .id(("radio-seg", i))
                        .flex()
                        .items_baseline()
                        .gap(px(10.))
                        .py(px(8.))
                        .when(i > 0, |d| d.border_t_1().border_color(p.line))
                        .cursor_pointer()
                        .text_color(self.rt.motion().hover_color(hkey.as_str(), p.ink, p.accent))
                        .child(self.rt.motion().hover_probe(hkey2.clone(), hkey2))
                        .child(
                            div()
                                .flex_none()
                                .w(px(18.))
                                .font_family("Consolas")
                                .text_size(px(10.))
                                .text_color(p.dim)
                                .child(format!("{:02}", i + 1)),
                        )
                        .child(
                            div()
                                .flex_none()
                                .font_family("Consolas")
                                .text_size(px(10.5))
                                .text_color(p.accent)
                                .child(stamp),
                        )
                        .child(div().flex_1().min_w_0().text_size(px(12.)).child(text))
                        .child(
                            div()
                                .flex_none()
                                .font_family("Consolas")
                                .text_size(px(10.))
                                .text_color(p.dim)
                                .child(format!("+{dur}")),
                        )
                        .on_click(cx.listener(move |this, _, _, cx| this.radio_seg_play(i, cx))),
                );
            }
            let playable = !segs.is_empty();
            card_shell(p, "个人电台", &label).child(rr).child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .pt(px(10.))
                    .border_t_1()
                    .border_color(p.line)
                    .child(
                        ui::pill_button(self.rt.motion(), p, "▶ 播放电台", true)
                            .id("radio-play")
                            .when(!playable, |d| d.opacity(0.45))
                            .on_click(cx.listener(|this, _, _, cx| {
                                if !this.ui.radio_segs().is_empty() {
                                    this.radio_seg_play(0, cx);
                                }
                            })),
                    )
                    .child(
                        ui::pill_button(self.rt.motion(), p, "生成今日", false)
                            .id("radio-day")
                            .tooltip(ui::tip("从摘录本挑近 24 小时的片段，拼一期今日个人电台"))
                            .on_click(cx.listener(|this, _, _, cx| this.radio_build(1, cx))),
                    )
                    .child(
                        ui::pill_button(self.rt.motion(), p, "生成本周", false)
                            .id("radio-week")
                            .tooltip(ui::tip("从摘录本挑近 7 天的片段，拼一期本周个人电台"))
                            .on_click(cx.listener(|this, _, _, cx| this.radio_build(7, cx))),
                    )
                    .children(playable.then(|| {
                        ui::pill_button(self.rt.motion(), p, "导出混剪 m4a", true)
                            .id("radio-export-mix")
                            .tooltip(ui::tip(
                                "用本机 ffmpeg 把各段裁出并拼成一个 m4a（需对应单集已下载到本机）",
                            ))
                            .on_click(cx.listener(|this, _, _, cx| this.radio_export_mix(cx)))
                    }))
                    .children(playable.then(|| {
                        ui::pill_button(self.rt.motion(), p, "清空", false)
                            .id("radio-clear")
                            .tooltip(ui::tip("清空当前个人电台"))
                            .on_click(cx.listener(|this, _, _, cx| this.radio_clear(cx)))
                    })),
            )
            });

        // 真壳空队列走 `emptyLine(..., 去播客库)`，且 `.card:has(.empty-line)` 会撤掉
        // 外层卡片；所有主题统一为独立的 `.empty-line`（上下 14px 外距），不再套双框。
        let list = if queue.is_empty() {
            div().my(px(14.)).child(Self::con_empty(
                p,
                "队列是空的。在播客或单集页点“＋ 队列”。",
                Some(
                    ui::pill_button(self.rt.motion(), p, "去播客库", false)
                        .id("q-go-lib")
                        .on_click(cx.listener(|this, _, _, cx| this.go(Page::Library, cx)))
                        .into_any_element(),
                ),
                210.,
                0.,
            ))
        } else {
            let body = card_shell(p, "", "").child(list);
            if p.pack.island() {
                div().mt(px(14.)).child(body)
            } else {
                body
            }
        };

        let footer = div()
            .flex()
            .items_center()
            .justify_between()
            .mt(px(14.))
            .child(
                div()
                    .text_size(px(10.5))
                    .text_color(p.muted)
                    .child("按住行拖到目标位置即可重排；右键或末尾 × 移除。右侧可点「播放全部」。"),
            )
            .child(
                ui::pill_button(self.rt.motion(), p, "播放全部", true)
                    .id("play-all")
                    .when(self.library.queue().is_empty(), |d| d.opacity(0.45))
                    .on_click(cx.listener(|this, _, _, cx| {
                        if !this.library.queue().is_empty() {
                            this.play_index(0, cx);
                        }
                    })),
            );

        // 真壳队列页没有底部提示条与「播放全部」，只有一张卡
        let page = div()
            .flex()
            .flex_col()
            .when(p.kind == crate::theme::Kind::Console, |el| {
                el.px(px(26.)).pt(px(26.)).pb(px(46.))
            })
            .child(head)
            .child(rules_box)
            .child(radio_box)
            .child(list);
        if p.kind == crate::theme::Kind::Console
            || p.pack.poster()
            || self.library.queue().is_empty()
        {
            page
        } else {
            page.child(footer)
        }
    }

    /// 从队列按单集 id 移除：末尾 × 与右键共用同一逻辑。
    fn remove_queue_episode(&mut self, remove_id: &str, cx: &mut gpui::Context<Self>) {
        if let Some(pos) = self.library.queue().iter().position(|e| e.id == remove_id) {
            // 只有删掉的正好是正在播的那一集才归零；
            // 删别的行不能把当前播放位置也一并 reset 掉（以前会把音频拉回 0）
            let was_current = self.library.current() == pos;
            self.library.queue_mut().remove(pos);
            if self.library.current() > pos {
                *self.library.current_mut() -= 1;
            }
            if self.library.current() >= self.library.queue().len() {
                *self.library.current_mut() = self.library.queue().len().saturating_sub(1);
            }
            if was_current {
                self.set_elapsed(0.);
            }
            self.save();
            self.toast("已从队列移除", cx);
            cx.notify();
        }
    }

    /// 队列拖动重排：把第 from 集插到第 to 位（当前播放跟着挪，不换集）。
    pub fn move_queue_item(&mut self, from: usize, to: usize, cx: &mut gpui::Context<Self>) {
        if from >= self.library.queue().len() || to >= self.library.queue().len() || from == to {
            return;
        }
        let ep = self.library.queue_mut().remove(from);
        self.library.queue_mut().insert(to, ep);
        if self.library.current() == from {
            *self.library.current_mut() = to;
        } else if from < self.library.current() && to >= self.library.current() {
            *self.library.current_mut() -= 1;
        } else if from > self.library.current() && to <= self.library.current() {
            *self.library.current_mut() += 1;
        }
        self.save();
        self.toast(format!("已把第 {} 集移到第 {} 位", from + 1, to + 1), cx);
    }

    // —— 历史 ——
}
