//! 单集详情页（console + 普通主题共用一套真壳骨架）：
//! `ep-head`（返回节目 / 日期·时长）→ `detail-hero ep-hero`（44 封面 / EPISODE /
//! 单行大标题 / 节目名 + 字幕标签 / 播放单集 + 离线 + ⋯ 更多）→
//! `episode.body.before` 插件槽（p20 / 广告 / 问答）→ 简介卡。

use crate::app::{AppState, Page, Sheet};
use crate::app::{episode_date, show_time};
use crate::player::*;
use crate::state::ui::StudyView;
use crate::theme::Palette;
use crate::ui::{self, SERIF};
use gpui::{BoxShadow, Context, Div, FontWeight, Hsla, div, point, px};

impl AppState {
    pub(crate) fn page_episode_detail(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let Some(ep) = self.detail_episode() else {
            return self.episode_missing(p, cx);
        };
        let builtin = self
            .library
            .catalog()
            .shows
            .iter()
            .any(|s| s.slug == ep.slug);
        let back_slug = ep.slug.clone();
        let back_exists = self.show_by_slug(&back_slug).is_some();
        let fav = self.library.favorites().contains(&ep.id);
        let played = self.is_played(&ep);
        let got = self.library.downloaded().contains(&ep.id)
            || self.library.dl_files().iter().any(|f| f.id == ep.id);
        let offline_tr = self
            .library
            .dl_files()
            .iter()
            .any(|f| f.id == ep.id && f.has_tr);
        let cap_on = self.module_on("transcript");
        let cues_n = self.cues_ref().len();
        let doc_settled =
            self.rt.doc_for() == &ep.id && self.rt.doc().is_none() && self.rt.doc_fetch().is_none();
        let has_transcript = !ep.transcript_url.is_empty() || cues_n > 0 || builtin;
        let poster = p.pack.poster();
        let g2 = p.pack == crate::theme::Pack::Glass2;
        let mt = p.pack == crate::theme::Pack::MonoTech;
        let mx = p.pack == crate::theme::Pack::MinimalMaxi;
        // 文案只说当前真实状态：已载入的稿子才写「含双语文字稿」，有来源但没拉 / 拉失败的
        // 分开标「待加载 / 不可用」，不再凭目录条目一律写「含双语文字稿」。
        let ep_label = if poster {
            "网页版仅音频"
        } else if !cap_on {
            if builtin { "无字幕" } else { "仅音频" }
        } else if cues_n > 0 {
            "含双语文字稿"
        } else if ep.transcript_url.is_empty() {
            if builtin { "无字幕" } else { "仅音频" }
        } else if doc_settled {
            "文字稿不可用"
        } else {
            "文字稿待加载"
        };

        // ep-head：左「← 返回节目」，右「YYYY/MM/DD · hh:mm:ss」
        let back_key = "ep-back";
        let back_col = self
            .rt
            .motion()
            .hover_color(back_key, p.muted, p.accent_ink);
        let back_btn = div()
            .id(back_key)
            .relative()
            .flex()
            .items_center()
            .gap(px(4.))
            .text_size(crate::ui::fs(12.5))
            .text_color(back_col)
            .cursor_pointer()
            .child("← 返回节目")
            .child(self.rt.motion().hover_probe(back_key, back_key))
            .on_click(cx.listener(move |this, _, _, cx| {
                if back_exists {
                    this.open_show(&back_slug, cx);
                } else {
                    this.go(Page::Library, cx);
                }
            }));
        let (date, time) = if poster {
            // 真壳 `formatDate`（toLocaleDateString('zh-CN') → 2026/11/9）与 `fmtDuration`
            // （不到 1 小时不带小时位 → 49:54）：海报墙单集页头部显示的是这两个原始格式。
            let d = episode_date(&ep)
                .split('/')
                .map(|part| part.trim_start_matches('0').to_string())
                .map(|part| {
                    if part.is_empty() {
                        "0".to_string()
                    } else {
                        part
                    }
                })
                .collect::<Vec<_>>()
                .join("/");
            let t = if ep.seconds > 0 {
                let s = ep.seconds;
                let h = s / 3600;
                let m = (s % 3600) / 60;
                let sec = s % 60;
                if h > 0 {
                    format!("{h}:{m:02}:{sec:02}")
                } else {
                    format!("{m:02}:{sec:02}")
                }
            } else {
                String::new()
            };
            (d, t)
        } else {
            let d = episode_date(&ep);
            let t = if ep.seconds > 0 {
                show_time(ep.seconds)
            } else {
                String::new()
            };
            (d, t)
        };
        let head_meta = if ep.date.is_empty() {
            time
        } else if time.is_empty() {
            date
        } else {
            format!("{date} · {time}")
        };
        let ep_head = div()
            .flex()
            .items_center()
            .justify_between()
            .gap(px(12.))
            .w_full()
            .pt(px(2.))
            .pb(px(14.))
            .child(back_btn)
            .child(
                div()
                    .font_family("Consolas")
                    .text_size(crate::ui::fs(10.5))
                    .text_color(p.dim)
                    .child(head_meta),
            );

        // 播放单集
        let ep_play = ep.clone();
        let play_btn = ui::pill_button(self.rt.motion(), p, "▶ 播放单集", true)
            .id("ep-play")
            .on_click(cx.listener(move |this, _, _, cx| {
                this.play_episode(ep_play.clone(), cx);
            }));
        // 离线按钮：真实状态标签
        let offline_label = if !got {
            "⤓ 整集下载"
        } else if offline_tr {
            "✓ 离线+字幕"
        } else {
            "✓ 仅音频"
        };
        let ep_dl = ep.clone();
        let dl_btn = self.gate(
            self.module_on("offline"),
            ui::btn_ghost(self.rt.motion(), p, "ep-dl", offline_label)
                .id("ep-dl")
                .tooltip(crate::ui::tip("整集下载会同时保存文字稿"))
                .on_click(cx.listener(move |this, _, _, cx| {
                    if this.library.downloaded().contains(&ep_dl.id)
                        || this.library.dl_files().iter().any(|f| f.id == ep_dl.id)
                    {
                        this.dl_remove(&ep_dl.id, cx);
                    } else {
                        this.ep_download(&ep_dl.id, cx);
                    }
                    cx.notify();
                })),
        );
        // ⋯ 更多菜单
        let more_btn = self.episode_more_btn(p, &ep, fav, played, has_transcript, cx);

        let actions = div()
            .flex()
            .items_center()
            .flex_wrap()
            .gap(px(8.))
            .child(play_btn)
            .when(self.module_on("offline"), |d| d.child(dl_btn))
            .child(more_btn);

        let cover_r = if p.sharp { 0. } else { 8. };
        // AES-01：单集页改成大幅封面左栏（海报墙包 220px、无圆角无描边），不再是 46px 缩略图。
        let art_size = if poster {
            220.
        } else if mx {
            60.
        } else {
            44.
        };
        let art = div()
            .flex_none()
            .w(px(44.))
            .h(px(44.))
            .overflow_hidden()
            .rounded(if p.sharp { px(0.) } else { px(8.) })
            .border_1()
            .border_color(if p.sharp { p.line2 } else { p.line })
            .when(poster, |d| {
                d.size(px(220.))
                    .rounded(px(0.))
                    .border_color(crate::theme::tokens::clear())
            })
            .when(mx, |d| {
                d.size(px(60.)).rounded(px(4.)).border_color(p.line2)
            })
            .child(ui::cover(
                self.rt.art(),
                ui::initial_of(&ep.show),
                art_size,
                &ep.slug,
                if poster { 0. } else { cover_r },
            ));

        let eyebrow = div()
            .font_family("Consolas")
            .text_size(crate::ui::fs(10.5))
            .line_height(crate::ui::fs(14.7))
            .font_weight(FontWeight::BOLD)
            .text_color(if poster || g2 { p.accent } else { p.accent_ink })
            .when(poster, |d| {
                d.font_family(p.font()).text_size(crate::ui::fs(11.))
            })
            .when(g2, |d| {
                d.font_family(p.font())
                    .text_size(crate::ui::fs(11.))
                    .text_color(p.accent)
            })
            .when(mt, |d| {
                d.font_family("Consolas").text_color(p.accent).mb(px(8.))
            })
            .when(mx, |d| {
                d.font_family(p.font())
                    .text_size(crate::ui::fs(10.5))
                    .text_color(p.accent)
                    .mb(px(5.))
            })
            .mb(px(7.))
            .child(ui::tracked("EPISODE"));
        let title = div()
            .font_family("Segoe UI")
            .text_size(crate::ui::fs(26.))
            .line_height(crate::ui::fs(31.72))
            .font_weight(if p.sharp {
                FontWeight::SEMIBOLD
            } else {
                FontWeight::EXTRA_BOLD
            })
            .when(mt, |d| {
                d.font_family("Consolas")
                    .font_weight(FontWeight::BOLD)
                    .text_size(crate::ui::fs(27.))
                    .text_color(p.bright)
            })
            .when(mx, |d| {
                d.text_size(crate::ui::fs(26.))
                    .line_height(crate::ui::fs(32.))
                    .font_weight(FontWeight::BOLD)
                    .mb(px(8.))
            })
            .text_color(p.ink)
            .mt(px(4.))
            .mb(px(10.))
            .whitespace_nowrap()
            .overflow_hidden()
            .text_ellipsis()
            .child(ep.title.clone());
        let meta = div()
            .flex()
            .items_center()
            .flex_wrap()
            .gap(px(12.))
            .mb(px(13.))
            .text_size(crate::ui::fs(11.))
            .line_height(crate::ui::fs(15.5))
            .when(mt, |d| {
                d.font_family("Consolas").text_size(crate::ui::fs(11.5))
            })
            .when(mx, |d| {
                d.text_size(crate::ui::fs(12.)).gap(px(10.)).mb(px(10.))
            })
            .text_color(p.muted)
            .child(div().child(ep.show.clone()))
            .child(div().child(ep_label));
        let hero = div()
            .relative()
            .flex()
            .items_start()
            .gap(px(20.))
            .w_full()
            .p(px(22.))
            .bg(if p.sharp { p.panel2 } else { p.panel })
            .border_1()
            .border_color(if g2 {
                crate::theme::tokens::fixed_rgba_7f91ff59()
            } else {
                p.line
            })
            .rounded(if p.sharp {
                px(0.)
            } else if g2 {
                px(12.)
            } else {
                px(8.)
            })
            .when(g2, |d| {
                d.p(px(26.)).bg(gpui::linear_gradient(
                    135.,
                    gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_e6ebffd9(), 0.),
                    gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_b6c5ffe6(), 1.),
                ))
            })
            .when(p.pack == crate::theme::Pack::LiquidGlass, |d| {
                // 真壳 LG `.detail-hero`：accent 12%→28% 混 panel 的玻璃渐变 + 14% 白描边。
                d.rounded(px(8.))
                    .border_color(crate::theme::tokens::fixed_rgba_ffffff24())
                    .bg(gpui::linear_gradient(
                        115.,
                        gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_2f3c55e6(), 0.),
                        gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_5a6985e6(), 1.),
                    ))
            })
            .when(mt, |d| {
                d.p(px(24.))
                    .rounded(px(2.))
                    .border_color(crate::theme::tokens::fixed_rgba_c6ff3d59())
                    .bg(gpui::linear_gradient(
                        135.,
                        gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_455324ff(), 0.),
                        gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_2f381bff(), 1.),
                    ))
            })
            .when(mx, |d| {
                // 真壳 minimal-maxi 单集 hero：浅粉渐变、8px 圆角、细粉描边、无左竖条。
                d.px(px(22.))
                    .py(px(18.))
                    .gap(px(16.))
                    .rounded(px(8.))
                    .border_color(crate::theme::tokens::fixed_rgba_e4938d80())
                    .bg(gpui::linear_gradient(
                        135.,
                        gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_f8cbc6ff(), 0.),
                        gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_f3b5b0ff(), 1.),
                    ))
            })
            .when(poster, |d| {
                // AES-01：单集页不再套描边圆角大卡——大幅封面左栏 + 正文右栏直接落在暗房底上。
                d.p(px(6.))
                    .rounded(px(0.))
                    .border_color(crate::theme::tokens::clear())
                    .bg(crate::theme::tokens::clear())
                    .gap(px(28.))
            })
            .overflow_hidden()
            .when(p.sharp && !mt && !mx, |el| {
                el.child(
                    div()
                        .absolute()
                        .top(px(0.))
                        .left(px(0.))
                        .bottom(px(0.))
                        .w(px(3.))
                        .bg(p.accent),
                )
            })
            .child(art)
            .child(
                div()
                    .flex_1()
                    .min_w(px(0.))
                    .flex()
                    .flex_col()
                    .items_start()
                    .child(eyebrow)
                    .child(title)
                    .child(meta)
                    .child(actions),
            );

        // 插件槽 episode.body.before：面板取的是「当前播放集」的字幕/广告/问答数据，
        // 预览别的单集时不挂，避免张冠李戴。
        let same_as_current = self.current_episode().is_some_and(|c| c.id == ep.id);
        let (p20, ad_panel) = if same_as_current {
            (self.p20_panel(p, cx), self.ad_panel(p, cx))
        } else {
            (None, None)
        };
        let ask = if same_as_current && self.plugin_on("ask") {
            Some(self.ask_panel(p, cx))
        } else {
            None
        };
        let mindmap = if same_as_current {
            Some(self.mindmap_panel(p, cx))
        } else {
            None
        };
        let overview = if same_as_current {
            Some(self.overview_panel(p, cx))
        } else {
            None
        };

        // 简介卡
        let desc = ep.desc.trim();
        let mut intro = div()
            .flex()
            .flex_col()
            .w_full()
            .mt(px(16.))
            .p(px(if poster { 24. } else { 18. }))
            .bg(if poster { p.surface() } else { p.panel })
            .border_1()
            .border_color(if poster { p.surface_line() } else { p.line })
            .rounded(if p.sharp {
                px(0.)
            } else if poster {
                p.r(14.)
            } else if g2 {
                px(22.)
            } else {
                px(10.)
            })
            .when(mt, |d| {
                d.mt(px(16.))
                    .p(px(24.))
                    .bg(p.panel)
                    .border_color(p.line)
                    .rounded(px(0.))
            })
            .when(mx, |d| {
                d.mt(px(16.))
                    .p(px(24.))
                    .bg(p.panel)
                    .border_color(p.line2)
                    .rounded(px(2.))
            })
            .when(g2, |d| d.mt(px(18.)).p(px(26.)))
            // AES-01：单集页简介不再套描边圆角卡——靠留白分区，文字直接落在暗房底上。
            .when(poster, |d| {
                d.mt(px(28.))
                    .p(px(0.))
                    .bg(crate::theme::tokens::clear())
                    .border_color(crate::theme::tokens::clear())
                    .rounded(px(0.))
            })
            .when(p.pack.island(), |d| super::island_glass(p, d));
        if mt {
            intro = intro.child(
                div()
                    .font_family("Consolas")
                    .text_size(crate::ui::fs(14.))
                    .font_weight(FontWeight::BOLD)
                    .text_color(p.ink)
                    .mb(px(16.))
                    .child("简介"),
            );
        } else if mx {
            intro = intro.child(
                div()
                    .text_size(crate::ui::fs(15.))
                    .font_weight(FontWeight::BOLD)
                    .text_color(p.ink)
                    .mb(px(14.))
                    .child("简介"),
            );
        } else if p.sharp {
            intro = intro.child(
                div()
                    .font_family("Consolas")
                    .text_size(crate::ui::fs(11.))
                    .text_color(p.muted)
                    .pt(px(9.))
                    .pb(px(13.))
                    .border_t_1()
                    .border_color(p.line)
                    .child(ui::tracked("简介")),
            );
        } else {
            intro = intro.child(
                div()
                    .text_size(crate::ui::fs(if poster || g2 { 15. } else { 13. }))
                    .font_weight(if poster {
                        FontWeight::BOLD
                    } else {
                        FontWeight::SEMIBOLD
                    })
                    .text_color(p.ink)
                    .mb(px(if poster { 14. } else { 12. }))
                    .child("简介"),
            );
        }
        if desc.is_empty() {
            intro = intro.child(
                div()
                    .text_size(crate::ui::fs(12.5))
                    .text_color(p.muted)
                    .child("该 feed 没有提供单集简介。"),
            );
        } else {
            let desc_len = desc.chars().count();
            let collapsible = desc_len > 260;
            let open = self.ui.desc_open() == ep.id.as_str();
            let last_ch = desc.chars().last().unwrap_or('.');
            // 站点目录把简介截在约 400 字，可能断在词中间：展开时顺手拉一次完整 feed 换全文。
            let clipped = desc_len >= 380
                || (desc_len >= 260
                    && !matches!(
                        last_ch,
                        '.' | '!'
                            | '?'
                            | '。'
                            | '！'
                            | '？'
                            | '…'
                            | '"'
                            | '”'
                            | ')'
                            | '）'
                            | '」'
                            | '』'
                    ));
            let shown: String = if !collapsible || open {
                desc.to_string()
            } else {
                let cut: String = desc.chars().take(220).collect();
                format!("{}…", cut.trim_end())
            };
            for para in shown.split("\n\n").map(str::trim).filter(|s| !s.is_empty()) {
                intro = intro.child(
                    div()
                        .max_w(px(600.))
                        .mb(px(10.))
                        .when(mt, |d| {
                            d.font_family("Consolas")
                                .max_w(px(680.))
                                .text_size(crate::ui::fs(14.5))
                                .line_height(crate::ui::fs(28.))
                                .text_color(p.soft)
                        })
                        .when(mx, |d| {
                            d.font_family(p.font())
                                .max_w(px(680.))
                                .text_size(crate::ui::fs(15.5))
                                .line_height(crate::ui::fs(27.))
                                .text_color(p.muted)
                        })
                        .font_family(if p.sharp { SERIF } else { "Segoe UI" })
                        .text_size(crate::ui::fs(if poster || g2 { 15.5 } else { 15. }))
                        .line_height(crate::ui::fs(if poster || g2 { 27.1 } else { 25.5 }))
                        .text_color(if poster {
                            crate::theme::tokens::fixed_rgba_f7f4eea8()
                        } else {
                            p.muted
                        })
                        .child(para.to_string()),
                );
            }
            if collapsible {
                let lbl_size = crate::ui::fs(if poster || g2 { 15.5 } else { 15. });
                let mut row = div().flex().items_center().gap(px(10.)).mt(px(2.));
                if open {
                    row = row.child(
                        ui::pill_button(self.rt.motion(), p, "收起", false)
                            .id("ep-desc-less")
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.ui.desc_open_mut().clear();
                                cx.notify();
                            })),
                    );
                    if builtin && clipped && !self.rt.show_feeds().contains_key(&ep.slug) {
                        let msg = if self.rt.show_feed_errors().contains_key(&ep.slug) {
                            "未能加载完整简介"
                        } else if self.rt.show_feed_loading().contains(&ep.slug) {
                            "正在加载全文…"
                        } else {
                            ""
                        };
                        if !msg.is_empty() {
                            row =
                                row.child(div().text_size(lbl_size).text_color(p.muted).child(msg));
                        }
                    }
                } else {
                    let id_click = ep.id.clone();
                    let slug_click = ep.slug.clone();
                    let want_full = builtin && clipped;
                    row = row.child(
                        ui::pill_button(self.rt.motion(), p, "展开全文", false)
                            .id("ep-desc-more")
                            .on_click(cx.listener(move |this, _, _, cx| {
                                *this.ui.desc_open_mut() = id_click.clone();
                                if want_full && !this.rt.show_feeds().contains_key(&slug_click) {
                                    this.load_show_feed(&slug_click, cx);
                                }
                                cx.notify();
                            })),
                    );
                }
                intro = intro.child(row);
            }
        }

        let base = div()
            .flex()
            .flex_col()
            .px(px(if p.kind == crate::theme::Kind::Console && !poster {
                26.
            } else {
                0.
            }))
            .pt(px(if poster { 4. } else { 22. }))
            .pb(px(if poster { 24. } else { 46. }))
            .child(ep_head)
            .child(hero);
        if poster {
            base.child(intro)
                .children(p20)
                .children(ad_panel)
                .children(ask)
                .children(overview)
                .children(mindmap)
        } else {
            base.children(p20)
                .children(ad_panel)
                .children(ask)
                .children(overview)
                .children(mindmap)
                .child(intro)
        }
    }

    fn episode_missing(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let slug = self.library.show_slug().clone();
        let has_show = self.show_by_slug(&slug).is_some();
        div()
            .px(px(
                if p.kind == crate::theme::Kind::Console && !p.pack.poster() {
                    26.
                } else {
                    0.
                },
            ))
            .pt(px(
                if p.kind == crate::theme::Kind::Console && !p.pack.poster() {
                    26.
                } else {
                    0.
                },
            ))
            .pb(px(46.))
            .child(
                div()
                    .w_full()
                    .py(px(120.))
                    .flex()
                    .flex_col()
                    .items_center()
                    .justify_center()
                    .gap(px(14.))
                    .rounded(px(12.))
                    .border_1()
                    .border_color(p.line)
                    .bg(p.panel)
                    .child(
                        div()
                            .size(px(30.))
                            .rounded(px(999.))
                            .border_1()
                            .border_color(p.line)
                            .flex()
                            .items_center()
                            .justify_center()
                            .child(div().size(px(6.)).rounded(px(999.)).bg(p.accent2)),
                    )
                    .child(
                        div()
                            .text_size(crate::ui::fs(13.))
                            .text_color(p.ink)
                            .child("找不到这一集。"),
                    )
                    .child(
                        ui::btn_ghost(self.rt.motion(), p, "epc-missing-back", "返回节目")
                            .id("epc-missing-back")
                            .on_click(cx.listener(move |this, _, _, cx| {
                                if has_show {
                                    this.open_show(&slug, cx);
                                } else {
                                    this.go(Page::Library, cx);
                                }
                            })),
                    ),
            )
    }

    fn episode_more_btn(
        &mut self,
        p: &Palette,
        ep: &crate::data::Episode,
        fav: bool,
        played: bool,
        has_transcript: bool,
        cx: &mut Context<Self>,
    ) -> gpui::Stateful<Div> {
        // 动作表：与真壳 moreActions 同序（视频动作在无 videoUrl 时不出现）
        let mut items: Vec<(&'static str, u8)> = Vec::new();
        if self.module_on("study") && has_transcript {
            items.push(("AI 总结", 0));
        }
        if !ep.video_url.is_empty() {
            items.push(("▶ 视频", 6));
        }
        items.push(("＋ 队列", 1));
        items.push((if fav { "★ 已收藏" } else { "☆ 收藏" }, 2));
        items.push((
            if played {
                "✓ 已听"
            } else {
                "○ 标记已听"
            },
            3,
        ));
        items.push(("＋ 列表", 4));
        items.push(("复制链接", 5));

        let open = self.ui.ep_more_menu().is_some();
        let key = "ep-more";
        // 真壳 `<details class="more-menu"><summary class="btn ghost">⋯</summary>`：
        // 36 高 ghost 按钮，内容只有省略号 + CSS ::after 的 ⌄（打开时旋转成 ⌃）。
        let hover_line = Hsla::from(p.accent).opacity(0.45);
        let border_col: Hsla = if open {
            p.accent_ink.into()
        } else {
            self.rt.motion().hover_color(key, p.line, hover_line)
        };
        let col: Hsla = if open {
            p.accent_ink.into()
        } else {
            self.rt.motion().hover_color(key, p.muted, p.ink)
        };
        let ep_id = ep.id.clone();
        let slug = ep.slug.clone();
        let mut wrap = div()
            .id(key)
            .relative()
            .flex()
            .items_center()
            .justify_center()
            .gap(px(7.))
            .h(px(36.))
            .px(px(14.))
            .rounded(if p.pack == crate::theme::Pack::MinimalMaxi {
                px(999.)
            } else {
                p.r(8.)
            })
            .border_1()
            .border_color(border_col)
            .bg(p.panel)
            .text_size(crate::ui::fs(12.5))
            .font_weight(FontWeight::BOLD)
            .text_color(col)
            .cursor_pointer()
            .child(
                div()
                    .text_size(crate::ui::fs(13.))
                    .line_height(crate::ui::fs(1.))
                    .child("⋯"),
            )
            .child(
                div()
                    .text_size(crate::ui::fs(11.))
                    .line_height(crate::ui::fs(1.))
                    .text_color(if open { p.accent_ink } else { p.muted })
                    .child(if open { "⌃" } else { "⌄" }),
            )
            .when(!open, |d| d.tooltip(crate::ui::tip("更多操作")))
            .child(self.rt.motion().hover_probe(key, key))
            .on_click(cx.listener(move |this, ev: &gpui::ClickEvent, window, cx| {
                if this.ui.ep_more_menu().is_some() {
                    *this.ui.ep_more_menu_mut() = None;
                    cx.notify();
                    return;
                }
                let pos = ev.position();
                let ax = pos.x.as_f32() - 33.;
                let ay = pos.y.as_f32() - 18.;
                let n = this.episode_more_len();
                let mw = 200.;
                let mh = 12. + n as f32 * 34. + (n.saturating_sub(1)) as f32 * 2.;
                let vp = (
                    f32::from(window.viewport_size().width).max(320.),
                    f32::from(window.viewport_size().height).max(240.),
                );
                let anchor = crate::place::Rect::new(ax, ay + 36., 66., 0.);
                let pl = crate::place::place(
                    anchor,
                    (mw, mh),
                    vp,
                    crate::place::Side::Bottom,
                    crate::place::AlignX::End,
                    10.,
                    12.,
                );
                *this.ui.ep_more_menu_mut() = Some((pl.x, pl.y, pl.w, pl.h));
                cx.notify();
            }));
        if let Some((x, y, w, _)) = self.ui.ep_more_menu() {
            let mut menu = div()
                .flex()
                .flex_col()
                .gap(px(2.))
                .p(px(6.))
                .w(px(w.max(200.)))
                .bg(p.overlay_bg())
                .border_1()
                .border_color(p.line)
                .rounded(if p.sharp { px(0.) } else { px(8.) });
            if !p.sharp {
                menu = menu.shadow(vec![
                    BoxShadow::new(px(0.), px(12.), p.shadow().into()).blur_radius(px(28.)),
                ]);
            }
            for (i, (label, code)) in items.into_iter().enumerate() {
                let hkey = format!("ep-more-item-{i}");
                let tcol = self.rt.motion().hover_color(&hkey, p.muted, p.ink);
                let id = ep_id.clone();
                let slug = slug.clone();
                menu = menu.child(
                    div()
                        .id(("ep-more-o", i))
                        .relative()
                        .w_full()
                        .h(px(34.))
                        .px(px(10.))
                        .flex()
                        .items_center()
                        .rounded(p.r(6.))
                        .font_family("Segoe UI")
                        .text_size(crate::ui::fs(12.5))
                        .font_weight(FontWeight::SEMIBOLD)
                        .text_color(tcol)
                        .cursor_pointer()
                        .child(
                            self.rt
                                .motion()
                                .hover_wash(&hkey, Hsla::from(p.wash()), px(6.)),
                        )
                        .child(label)
                        .on_click(cx.listener(move |this, _, _, cx| {
                            *this.ui.ep_more_menu_mut() = None;
                            match code {
                                0 => this.study_open(Some(StudyView::Episode), cx),
                                1 => {
                                    if !this.library.queue().iter().any(|q| q.id == id)
                                        && let Some(e) = this.episode_by_id(&id)
                                    {
                                        this.library.queue_mut().push(e);
                                        this.save();
                                    }
                                    this.toast("已加入播放队列。", cx);
                                }
                                2 => {
                                    this.toggle_fav(&id);
                                    this.save();
                                }
                                3 => {
                                    this.toggle_played_id(&id);
                                    this.save();
                                }
                                4 => {
                                    *this.ui.sheet_mut() = Some(Sheet::AddPlaylist);
                                }
                                6 => {
                                    if let Some(e) = this.detail_episode() {
                                        this.video_play_episode(e, cx);
                                    }
                                }
                                _ => {
                                    let link =
                                        format!("{}#/episode/{}/{}", crate::data::SITE, slug, id);
                                    crate::app::copy_to_clipboard(&link);
                                    this.toast("已复制链接", cx);
                                }
                            }
                            cx.notify();
                        })),
                );
            }
            wrap = wrap.child(
                gpui::deferred(gpui::anchored().position(point(px(x), px(y))).child(menu))
                    .with_priority(42),
            );
        }
        wrap
    }

    fn episode_more_len(&self) -> usize {
        let ep_has = self
            .detail_episode()
            .map(|e| !e.transcript_url.is_empty())
            .unwrap_or(false)
            || !self.cues_ref().is_empty();
        let builtin = self
            .detail_episode()
            .map(|e| {
                self.library
                    .catalog()
                    .shows
                    .iter()
                    .any(|s| s.slug == e.slug)
            })
            .unwrap_or(false);
        let ai = self.module_on("study") && (ep_has || builtin);
        let video = self
            .detail_episode()
            .map(|e| !e.video_url.is_empty())
            .unwrap_or(false);
        5 + usize::from(ai) + usize::from(video)
    }
}
