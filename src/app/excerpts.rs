//! 摘录本（真壳 `builtin-plugins/distill/main.js`）。
//!
//! 行为对齐点：
//! - 取窗 = 当前句 + 前后各一句，空白压成一个空格（`mt_core::excerpt::window`）；
//! - 三条前置提示逐字照抄（没开集 / 没文字稿 / 还没播到有字幕）；
//! - 新的在最前，上限 500 条（`store::EXCERPT_MAX`）；
//! - toast「已收进摘录本 · 共 N 条」。

use crate::app::*;
use crate::store::{EXCERPT_MAX, Excerpt};
use crate::transcript::Cue;

use mt_core::excerpt::CueRef;

/// 36 进制时间串（真壳 `Date.now().toString(36)`）——只用于生成本地 id。
fn base36(mut n: u64) -> String {
    const DIGITS: &[u8] = b"0123456789abcdefghijklmnopqrstuvwxyz";
    if n == 0 {
        return "0".to_string();
    }
    let mut out = Vec::new();
    while n > 0 {
        out.push(DIGITS[(n % 36) as usize]);
        n /= 36;
    }
    out.reverse();
    String::from_utf8(out).unwrap_or_default()
}

impl AppState {
    /// 句尾：词级时间戳给不出就退到下一句起点，再不行按 +4 秒估。
    fn cue_end(cues: &[Cue], i: usize) -> f32 {
        if let Some(w) = cues[i].words.last()
            && w.e > cues[i].t
        {
            return w.e as f32;
        }
        if let Some(next) = cues.get(i + 1) {
            return next.t as f32;
        }
        cues[i].t as f32 + 4.
    }

    /// 「✂ 摘录」与全局热键「标记此刻」共用：把当前句前后一小段收进摘录本。
    /// 成功返回 `(摘录 id, 摘录文本)`；前置条件不满足时返回要展示给用户的提示。
    pub(crate) fn excerpt_add_here(&mut self) -> Result<(String, String), &'static str> {
        if !self.plugin_on("distill") {
            return Err("「随手摘录」插件已停用，可在设置 → 插件重新启用。");
        }
        let Some(ep) = self.current_episode().cloned() else {
            return Err("先在播放器里打开一集。");
        };
        let cues = self
            .rt
            .doc()
            .as_ref()
            .map(|d| d.cues.clone())
            .unwrap_or_default();
        if cues.is_empty() {
            return Err("这一集还没有文字稿，暂时只能记时间点（未保存）。");
        }
        let refs: Vec<CueRef<'_>> = cues
            .iter()
            .map(|c| CueRef {
                t: c.t as f32,
                end: 0.,
                en: &c.en,
            })
            .collect();
        let Some(idx) = mt_core::excerpt::cue_index_at(&refs, self.library.elapsed(), None) else {
            return Err("还没播到有字幕的位置，再放几秒。");
        };
        let Some((text, start, _)) = mt_core::excerpt::window(&refs, idx) else {
            return Err("还没播到有字幕的位置，再放几秒。");
        };
        let end = Self::cue_end(&cues, idx);
        let id = format!(
            "dst-{}-{:04x}",
            base36(crate::word::now_ms()),
            (crate::word::now_ms() % 0xffff) as u16
        );
        let card = Excerpt {
            id: id.clone(),
            show: ep.slug.clone(),
            show_name: ep.show.clone(),
            ep: ep.id.clone(),
            title: ep.title.clone(),
            t: start,
            end,
            text: text.clone(),
            at: crate::word::now_ms(),
            clip: String::new(),
        };
        self.library.excerpts_mut().insert(0, card);
        self.library.excerpts_mut().truncate(EXCERPT_MAX);
        let n = self.library.excerpts().len();
        crate::log_info!("distill", "摘录 {start:.2}..{end:.2}，共 {n} 条");
        Ok((id, text))
    }

    /// 「✂ 摘录」：把当前句前后一小段收进摘录本。
    pub fn excerpt_capture(&mut self, cx: &mut Context<Self>) {
        match self.excerpt_add_here() {
            Ok(_) => {
                let n = self.library.excerpts().len();
                self.save();
                self.toast(format!("已收进摘录本 · 共 {n} 条"), cx);
            }
            Err(msg) => self.toast(msg, cx),
        }
    }

    /// 全局热键「标记此刻」（Ctrl+Alt+M / 媒体键）：记下当前句并带「撤销」。
    pub fn mark_now(&mut self, cx: &mut Context<Self>) {
        match self.excerpt_add_here() {
            Ok((id, text)) => {
                let n = self.library.excerpts().len();
                self.save();
                crate::log_info!("distill", "标记此刻 {id}");
                let snippet = short(text.trim(), 16);
                self.toast_undo(
                    format!("已标记此刻 · 共 {n} 条「{snippet}」"),
                    crate::state::ui::UndoAction::ExcerptNew { id },
                    cx,
                );
            }
            Err(msg) => self.toast(msg, cx),
        }
    }

    /// 删一条（真壳 `data-dst-del`）。
    pub fn excerpt_remove(&mut self, id: &str, cx: &mut Context<Self>) {
        let before = self.library.excerpts().len();
        self.library.excerpts_mut().retain(|c| c.id != id);
        if self.library.excerpts().len() != before {
            self.save();
            crate::log_info!("distill", "删除摘录 {id}");
            cx.notify();
        }
    }

    /// 清空（真壳 `#dstClear`：先 confirm，由调用方弹确认）。
    pub fn excerpt_clear(&mut self, cx: &mut Context<Self>) {
        let n = self.library.excerpts().len();
        self.library.excerpts_mut().clear();
        *self.ui.excerpt_clear_ask_mut() = false;
        self.save();
        crate::log_info!("distill", "清空 {n} 条摘录");
        self.toast(format!("已清空 {n} 条摘录"), cx);
    }

    /// 导出 JSON（真壳 `mytranscript-distill.json`）。
    pub fn excerpt_export(&mut self, cx: &mut Context<Self>) {
        let n = self.library.excerpts().len();
        if n == 0 {
            return;
        }
        let payload = serde_json::json!({
            "version": 1,
            "exportedAt": crate::word::now_ms(),
            "cards": self.library.excerpts(),
        });
        let dir = crate::store::dir();
        let _ = std::fs::create_dir_all(&dir);
        let path = dir.join("mytranscript-distill.json");
        match std::fs::write(
            &path,
            serde_json::to_string_pretty(&payload).unwrap_or_default(),
        ) {
            Ok(()) => {
                crate::log_info!("distill", "导出 {}", path.display());
                self.toast(format!("已导出 {n} 条摘录"), cx);
            }
            Err(e) => self.toast(format!("导出失败：{e}"), cx),
        }
    }

    /// 点一条：同一集就 seek，别的集先切过去再 seek（真壳 `jumpTo`，延迟 400ms）。
    pub fn excerpt_jump(&mut self, ep: &str, t: f32, cx: &mut Context<Self>) {
        if self.current_episode().map(|e| e.id == ep).unwrap_or(false) {
            self.set_elapsed(t.max(0.));
            *self.ui.page_mut() = Page::Episode;
            cx.notify();
            return;
        }
        if let Some(i) = self.library.queue().iter().position(|e| e.id == ep) {
            let Some(ep_full) = self.library.queue().get(i).cloned() else {
                return;
            };
            // 换集必须重新起播：只 set_playing(true) 会接着放上一集的声音（len_ms 不为 0 走 resume）
            self.start_episode_at(&ep_full, t);
            *self.ui.page_mut() = Page::Episode;
            crate::log_info!("distill", "跳到 {ep} @ {t:.2}");
            cx.notify();
        }
    }
}
