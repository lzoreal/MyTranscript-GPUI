//! 金句卡片：光栅化预览、复制文字、下载 PNG。

use crate::app::*;

impl AppState {
    /// 「生成卡片」：把这一句画成 1080×1080 卡片（真壳 `studyQuoteCard` 的 canvas 等价物），
    /// **先落缓存目录并开预览浮层**（真壳点「生成卡片」→ `#quoteCardWrap` 里带「下载 PNG / 复制文字」），
    /// 是否进「下载」目录由浮层里的「下载 PNG」决定。
    ///
    /// 平台能力声明：GPUI 没有 canvas 2D，光栅化走 `sharecard`（Windows System.Drawing）；
    /// 非 Windows 返回 Err，由这里降级成 toast 说明，不静默失败。
    pub fn study_quote_card(&mut self, ci: usize, cx: &mut Context<Self>) {
        let Some(cue) = self.rt.doc().as_ref().and_then(|d| d.cues.get(ci).cloned()) else {
            return;
        };
        let show = self
            .current_episode()
            .map(|e| e.show.clone())
            .unwrap_or_default();
        let title = self
            .current_episode()
            .map(|e| e.title.clone())
            .unwrap_or_default();
        let time = mt_core::clock(cue.t as f32);
        let stem = format!("myt-quote-{}", cue.t as u32);
        let en = cue.en.clone();
        let zh = cue.zh.as_deref().unwrap_or("").to_string();
        // 复制文字：真壳 `cue.text / cue.zh / — 节目 · 集 · 时间`
        let mut lines: Vec<String> = vec![en.clone()];
        if let Some(z) = cue.zh.as_deref().map(str::trim).filter(|s| !s.is_empty()) {
            lines.push(z.to_string());
        }
        let meta = [show.as_str(), title.as_str(), time.as_str()]
            .iter()
            .map(|s| s.trim())
            .filter(|s| !s.is_empty())
            .collect::<Vec<_>>()
            .join(" · ");
        if !meta.is_empty() {
            lines.push(format!("— {meta}"));
        }
        let text = lines.join("\n");
        let stamp = [time.as_str(), show.as_str()]
            .iter()
            .map(|s| s.trim())
            .filter(|s| !s.is_empty())
            .collect::<Vec<_>>()
            .join(" · ");
        // 预览缓存：跟存档同目录（`MYT_STATE_DIR` 注入时也落在 verify-state 里，不污染用户下载夹）
        let dir = crate::store::dir().join("quote-cards");
        let seq = {
            *self.ui.quote_seq_mut() += 1;
            self.ui.quote_seq()
        };
        let tx = self.rt.bus().sender();
        let ok = crate::task::spawn("study-quote-card", move || {
            let res = {
                let card = crate::sharecard::Card {
                    kind: crate::sharecard::Kind::Quote,
                    show: &show,
                    title: &title,
                    en: &en,
                    zh: &zh,
                    time: &time,
                    stem: stem.clone(),
                };
                crate::sharecard::render_to(&card, &dir)
            };
            let _ = tx.send(crate::events::AppEvent::StudyQuoteCard {
                seq,
                stem,
                text,
                stamp,
                res,
            });
        });
        if !ok {
            self.toast("生成失败：起后台线程失败，请重试。", cx);
        }
    }

    /// 关掉金句卡预览（真壳 `studyCloseQuoteCard`：✕、点遮罩、Esc 都走这里）。
    pub fn quote_card_close(&mut self, cx: &mut Context<Self>) {
        *self.ui.quote_seq_mut() += 1;
        if self.ui.quote_card_mut().take().is_some() {
            cx.notify();
        }
    }

    /// 「复制文字」：真壳 `data-quote-copy` → `已复制卡片文字。` / `复制失败，请手动选择文本。`
    pub fn quote_card_copy(&mut self, cx: &mut Context<Self>) {
        let Some(card) = self.ui.quote_card().as_ref() else {
            return;
        };
        if card.text.trim().is_empty() {
            self.toast("复制失败，请手动选择文本。", cx);
            return;
        }
        crate::app::copy_to_clipboard(&card.text);
        self.toast("已复制卡片文字。", cx);
    }

    /// 「下载 PNG」：把预览图拷进「下载」目录（真壳 `data-quote-download` 的浏览器下载），
    /// 成功给 `金句卡片已保存。`，失败如实说清是哪一步。
    pub fn quote_card_download(&mut self, cx: &mut Context<Self>) {
        let Some(card) = self.ui.quote_card().as_ref() else {
            return;
        };
        let out = std::env::var_os("USERPROFILE")
            .map(std::path::PathBuf::from)
            .map(|h| h.join("Downloads"))
            .unwrap_or_else(std::env::temp_dir);
        let dst = out.join(format!("{}.png", card.stem));
        let msg = match std::fs::copy(&card.path, &dst) {
            // 真壳 `金句卡片已保存。`（浏览器下载完的 toast），路径只进日志
            Ok(_) => {
                crate::log_info!("study", "金句卡已保存 {}", dst.display());
                "金句卡片已保存。".to_string()
            }
            Err(e) => format!("保存失败：{e}"),
        };
        self.toast(msg, cx);
    }
}
