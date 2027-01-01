//! 全局破坏性操作确认框。
//!
//! 页面里只负责 `request_confirm(ConfirmAction::X)`，这里统一渲染遮罩+小卡，
//! 确认后执行原动作。避免清空历史/队列/本地数据在误点一下时不可逆发生。

use super::AppState;
use crate::state::ui::ConfirmAction;
use crate::theme::Palette;
use gpui::prelude::*;
use gpui::{AnyElement, Context, FontWeight, MouseButton, div, px};

impl AppState {
    pub(crate) fn request_confirm(&mut self, action: ConfirmAction, cx: &mut Context<Self>) {
        *self.ui.confirm_mut() = Some(action);
        cx.notify();
    }

    fn confirm_copy(&self, action: &ConfirmAction) -> (String, String, &'static str) {
        match action {
            ConfirmAction::ClearHistory => (
                "清除全部收听历史？".into(),
                "会删除本机的播放进度与收听流水，无法恢复；订阅与下载不受影响。".into(),
                "清除历史",
            ),
            ConfirmAction::ClearQueue => (
                "清空播放队列？".into(),
                "队列里的待播单集会全部移除，并停止当前播放。".into(),
                "清空队列",
            ),
            ConfirmAction::ClearInbox => (
                "清空收件箱？".into(),
                "收件箱里等待处理的单集会全部移除，之后可以再刷新订阅找回。".into(),
                "清空",
            ),
            ConfirmAction::ClearLocalFiles => (
                "清空本地文件列表？".into(),
                "只从列表移除记录，不会删除磁盘上的音频文件。".into(),
                "清空列表",
            ),
            ConfirmAction::ClearStudyCache => (
                "清空 AI 学习缓存？".into(),
                "已生成的讲解、问答与练习结果会被清掉，再次进入需要重新请求模型。".into(),
                "清空缓存",
            ),
            ConfirmAction::RemoveModel(id) => (
                "删除这个本地模型？".into(),
                format!(
                    "「{}」的模型文件会从磁盘移除，之后使用需重新下载或导入。",
                    self.model_name(id)
                ),
                "删除模型",
            ),
            ConfirmAction::RemoveSubscription(key) => {
                let name = self
                    .library
                    .catalog()
                    .shows
                    .iter()
                    .find(|s| &s.slug == key)
                    .map(|s| s.name.clone())
                    .or_else(|| {
                        self.library
                            .custom()
                            .iter()
                            .find(|c| c.slug().as_str() == key.as_str())
                            .map(|c| c.name.clone())
                    })
                    .unwrap_or_else(|| key.clone());
                (
                    format!("移除订阅「{name}」？"),
                    "会取消订阅；若是自定义 RSS，还会移除对应的已抓取单集。".into(),
                    "移除订阅",
                )
            }
            ConfirmAction::RevokePlugin(_key, name) => (
                format!("撤销「{name}」的授权？"),
                "插件会停用，依赖它的入口和后台能力一并关闭；下次加载时会重新询问授权。"
                    .into(),
                "撤销授权",
            ),
            ConfirmAction::ClearLocalData => (
                "清除本机全部数据？".into(),
                "存档文件会被删除，收藏、书签、笔记、订阅、队列与偏好设置都会回到默认值。这个操作不能撤销。".into(),
                "清除全部",
            ),
            ConfirmAction::TranscribeAfterDownload { id, fetch_failed } => {
                let model = self.dl_asr_model_label();
                let lead = if *fetch_failed {
                    "公开文字稿拉取失败。"
                } else {
                    ""
                };
                (
                    "音频已下载到本机".into(),
                    format!(
                        "{lead}这一集「{}」没有现成文字稿，要用本机模型「{model}」整集转写吗？",
                        self.dl_episode_title(id)
                    ),
                    "整集转写",
                )
            }
        }
    }

    fn confirm_cancel_label(&self, action: &ConfirmAction) -> &'static str {
        match action {
            ConfirmAction::TranscribeAfterDownload { .. } => "只保留音频",
            _ => "取消",
        }
    }

    fn apply_confirm(&mut self, action: ConfirmAction, cx: &mut Context<Self>) {
        match action {
            ConfirmAction::ClearHistory => {
                self.rt.saved_mut().progress.clear();
                self.library.listen_log_mut().clear();
                *self.ui.history_clear_mut() = true;
                self.save();
                self.toast("已清除本机收听记录", cx);
            }
            ConfirmAction::ClearQueue => {
                self.library.queue_mut().clear();
                *self.library.current_mut() = 0;
                self.set_elapsed(0.);
                self.set_playing(false);
                self.save();
                self.toast("队列已清空", cx);
            }
            ConfirmAction::ClearInbox => {
                self.inbox_clear();
                self.save();
                self.toast("已清空收件箱", cx);
            }
            ConfirmAction::ClearLocalFiles => {
                self.library.local_files_mut().clear();
                self.toast("已清空本地文件列表", cx);
            }
            ConfirmAction::ClearStudyCache => {
                *self.ui.study_ai_mut() = Default::default();
                self.toast("已清空学习缓存。", cx);
            }
            ConfirmAction::RemoveModel(id) => self.model_remove(&id, cx),
            ConfirmAction::RemoveSubscription(key) => self.remove_subscription(&key, cx),
            ConfirmAction::RevokePlugin(key, _name) => {
                if !self.prefs.off_modules().iter().any(|m| m == &key) {
                    self.prefs.off_modules_mut().push(key);
                }
                self.save();
                self.toast("已撤销授权，下次加载会重新询问。", cx);
            }
            ConfirmAction::ClearLocalData => {
                let _ = std::fs::remove_file(crate::store::path());
                self.library.favorites_mut().clear();
                self.library.downloaded_mut().clear();
                self.library.subscribed_mut().clear();
                // 「回到默认值」= 重新订阅全部内置节目（与首启种子一致）
                let defaults: Vec<String> = self
                    .library
                    .catalog()
                    .shows
                    .iter()
                    .map(|s| s.slug.clone())
                    .collect();
                self.library.subscribed_mut().extend(defaults);
                self.library.notes_mut().clear();
                self.prefs.off_modules_mut().clear();
                self.prefs.nav_hidden_mut().clear();
                self.prefs.sidebar_order_mut().clear();
                *self.prefs.auto_next_mut() = true;
                *self.prefs.remember_mut() = true;
                *self.prefs.skip_ads_mut() = false;
                *self.prefs.skip_chapter_ads_mut() = false;
                *self.prefs.lang_mut() = crate::store::LangMode::En;
                *self.prefs.queue_order_mut() = crate::store::QueueOrder::Sequential;
                *self.prefs.vol_cap_mut() = 1.;
                *self.prefs.skip_level_mut() = crate::store::SkipLevel::AdsPromo;
                *self.prefs.auto_refresh_h_mut() = 0;
                *self.rt.saved_mut() = Default::default();
                self.save();
                self.toast("本机数据已清除（存档文件已删）", cx);
            }
            ConfirmAction::TranscribeAfterDownload { id, .. } => {
                self.transcribe_downloaded(&id, cx);
            }
        }
        cx.notify();
    }

    pub(crate) fn confirm_layer(&self, p: &Palette, cx: &mut Context<Self>) -> Option<AnyElement> {
        let action = self.ui.confirm()?;
        let (title, body, ok_label) = self.confirm_copy(&action);
        let cancel_label = self.confirm_cancel_label(&action);
        let cancel = div()
            .id("confirm-cancel")
            .flex()
            .items_center()
            .justify_center()
            .h(px(36.))
            .px(px(16.))
            .rounded(p.r(8.))
            .border_1()
            .border_color(p.line2)
            .bg(p.overlay_bg())
            .text_size(crate::ui::fs(12.5))
            .text_color(p.ink)
            .cursor_pointer()
            .child(cancel_label)
            .on_click(cx.listener(|this, _, _, cx| {
                *this.ui.confirm_mut() = None;
                cx.notify();
            }));
        let ok = div()
            .id("confirm-ok")
            .flex()
            .items_center()
            .justify_center()
            .h(px(36.))
            .px(px(16.))
            .rounded(p.r(8.))
            .border_1()
            .border_color(p.accent)
            .bg(p.accent)
            .text_size(crate::ui::fs(12.5))
            .font_weight(FontWeight::SEMIBOLD)
            .text_color(p.on_accent)
            .cursor_pointer()
            .child(ok_label)
            .on_click(cx.listener(move |this, _, _, cx| {
                let Some(a) = this.ui.confirm() else {
                    return;
                };
                *this.ui.confirm_mut() = None;
                this.apply_confirm(a, cx);
            }));
        Some(
            div()
                .id("confirm-layer")
                .absolute()
                .top_0()
                .left_0()
                .size_full()
                .flex()
                .items_center()
                .justify_center()
                .bg(gpui::Hsla::from(crate::theme::tokens::black_80()))
                .on_mouse_down(
                    MouseButton::Left,
                    cx.listener(|this, _, _, cx| {
                        *this.ui.confirm_mut() = None;
                        cx.notify();
                    }),
                )
                .child(
                    div()
                        .w(px(420.))
                        .flex()
                        .flex_col()
                        .rounded(p.r(14.))
                        .border_1()
                        .border_color(p.line2)
                        .bg(p.overlay_bg())
                        .p(px(22.))
                        .on_mouse_down(
                            MouseButton::Left,
                            cx.listener(|_, _, _, cx| cx.stop_propagation()),
                        )
                        .child(
                            div()
                                .text_size(crate::ui::fs(15.))
                                .font_weight(FontWeight::SEMIBOLD)
                                .line_height(crate::ui::fs(22.))
                                .text_color(p.bright)
                                .child(title),
                        )
                        .child(
                            div()
                                .mt(px(8.))
                                .text_size(crate::ui::fs(12.5))
                                .line_height(crate::ui::fs(20.))
                                .text_color(p.muted)
                                .child(body),
                        )
                        .child(
                            div()
                                .mt(px(18.))
                                .flex()
                                .items_center()
                                .justify_end()
                                .gap(px(8.))
                                .child(cancel)
                                .child(ok),
                        ),
                )
                .into_any_element(),
        )
    }
}
