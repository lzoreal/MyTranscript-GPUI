//! 浮层动作层：开关面板、切视图、揭晓与评分、生词增删、播放与导出。
//!
//! 只改状态 + 发播放命令，不画任何东西；`cx.notify()` 由调用处统一。

use super::*;

impl AppState {
    pub fn study_open(&mut self, view: Option<StudyView>, cx: &mut Context<Self>) {
        if !self.module_on("study") {
            self.toast("AI 学英语模块已在设置里关闭", cx);
            return;
        }
        self.ui.study_mut().open = true;
        if let Some(v) = view {
            self.ui.study_mut().view = v;
        }
        self.ui.study_mut().reveal = false;
        self.study_sync_view();
        cx.notify();
    }

    pub fn study_close(&mut self, cx: &mut Context<Self>) {
        self.ui.study_mut().open = false;
        cx.notify();
    }

    pub fn study_set_view(&mut self, view: StudyView, cx: &mut Context<Self>) {
        self.ui.study_mut().view = view;
        // 真壳 `setStudyView`：切走再切回来，揭晓状态要重置
        self.ui.study_mut().reveal = false;
        self.study_sync_view();
        cx.notify();
    }

    /// 切到「要网络结果」的视图时，先把落盘的缓存搬进 UI。
    ///
    /// 真壳 `studyRenderAsk` / `studyRenderEpisode` 一进来就读 `studyCache` 与
    /// `studyAskStore`，所以切回问答/整集不该是空白，也不该重发请求。
    pub fn study_sync_view(&mut self) {
        match self.ui.study().view {
            StudyView::Card => self.study_open_current(),
            StudyView::Ask => self.study_load_ask(),
            StudyView::Episode => {
                self.study_open_episode();
                self.study_open_extra();
            }
            _ => {}
        }
    }

    /// 复习视图「显示答案」（真壳 `studyReviewRevealed = true`）。
    pub fn study_reveal(&mut self, cx: &mut Context<Self>) {
        self.ui.study_mut().reveal = true;
        cx.notify();
    }

    /// 四档评分（真壳 `study-grade` 的 0..3）：忘记 / 模糊 / 记得 / 很简单。
    pub fn study_grade(&mut self, grade: u8, cx: &mut Context<Self>) {
        let now = crate::word::now_ms();
        let Some(word) = self
            .library
            .study()
            .due_items(now)
            .first()
            .map(|v| v.word.clone())
        else {
            return;
        };
        if self.library.study_mut().review(&word, grade, now) {
            self.save();
            crate::log_info!("study", "复习 {} → 档 {grade}", word);
        }
        self.ui.study_mut().reveal = false;
        cx.notify();
    }

    /// 生词条目的「标记已掌握 / 恢复学习」（真壳 `data-study-status-vocab`）。
    pub fn study_toggle_known(&mut self, word: &str, cx: &mut Context<Self>) {
        let cur = self.library.study().status_of(word).unwrap_or("");
        let next = if cur == crate::store::STATUS_KNOWN {
            crate::store::STATUS_LEARNING
        } else {
            crate::store::STATUS_KNOWN
        };
        self.library.study_mut().mark(word, Some(next));
        self.save();
        cx.notify();
    }

    /// 移出生词本（真壳 `data-study-del-vocab`：只清三态 + 从 vocab 里删掉）。
    pub fn study_remove(&mut self, word: &str, cx: &mut Context<Self>) {
        let key = mt_core::study::clean(word);
        self.library
            .study_mut()
            .vocab
            .retain(|v| mt_core::study::clean(&v.word) != key);
        self.library.study_mut().mark(word, None);
        self.save();
        cx.notify();
    }

    /// ▶ 听原句 / ▶ 原句：定位到该词的起点并开始播。
    pub fn study_play(&mut self, start: f32, cx: &mut Context<Self>) {
        self.set_elapsed(start.max(0.));
        if !self.library.playing() {
            self.set_playing(true);
        }
        cx.notify();
    }

    /// ▶ 听本句 / 循环 3 次：播 `[start, end]` 这一小段，`loops` 次后自动停
    /// （真壳 `studyRuntime.playRange` → `audioTick`：`t >= end-0.06` 就该收）。
    pub fn study_play_range(&mut self, start: f32, end: f32, loops: u8, cx: &mut Context<Self>) {
        // 真壳同一处校验：时间戳不可用就直说，不要静悄悄定位到 0
        if !(start.is_finite() && end.is_finite()) || end <= start {
            self.toast("这一句没有可用的音频时间。", cx);
            return;
        }
        self.ui.practice_mut().stop_at = None;
        self.ui.study_mut().loop_range = Some((start, end, loops.max(1)));
        // 起播第一帧再跳：音频线程没起来时的 seek 会被丢掉（首次出声要 4–9 秒），
        // 直接 seek 会让 elapsed 被音频位置拉回 0，练习的 key 当场被判成换句。
        self.ui.study_mut().loop_armed = Some(start);
        if !self.library.playing() {
            self.set_playing(true);
        }
        cx.notify();
    }

    /// 生词条目 → ▶ 听本句（真壳 `studyPlayItem`）：跨集与缺时间戳各有专属文案。
    pub fn study_play_item(&mut self, word: &str, cx: &mut Context<Self>) {
        let Some(v) = self
            .library
            .study()
            .vocab
            .iter()
            .find(|v| v.word == word)
            .cloned()
        else {
            return;
        };
        // 生词记的是别的一集：切过去才能听（真壳同款提示，不做隐式切集）
        if let Some(cur) = self.current_episode()
            && !v.episode_id.is_empty()
            && v.episode_id != cur.id
        {
            self.toast("这条来自另一集，切到该集后可以听原句。", cx);
            return;
        }
        if v.end <= v.start {
            self.toast("这条还没有绑定原句音频。", cx);
            return;
        }
        self.study_play_range(v.start, v.end, 1, cx);
    }

    /// 导出 CSV（真壳 `studyExportCsv`）：存到存档目录 `exports/`，文件名同真壳。
    pub fn study_export(&mut self, cx: &mut Context<Self>) {
        if self.library.study().vocab.is_empty() {
            self.toast("生词本还是空的。".to_string(), cx);
            return;
        }
        let (y, m, d) = mt_core::study::ymd(crate::word::now_ms());
        let dir = crate::store::dir().join("exports");
        let _ = std::fs::create_dir_all(&dir);
        let path = dir.join(format!("myt-study-vocab-{y:04}-{m:02}-{d:02}.csv"));
        let csv = self.study_csv();
        match std::fs::write(&path, csv) {
            Ok(()) => {
                crate::log_info!("study", "导出 {}", path.display());
                self.toast("已导出生词本 CSV。".to_string(), cx);
            }
            Err(e) => self.toast(format!("导出失败：{e}"), cx),
        }
    }

    /// CSV 正文：表头与字段顺序照真壳，只保留本机有值的列。
    fn study_csv(&self) -> String {
        let cell = |s: &str| {
            if s.contains([',', '"', '\n']) {
                format!("\"{}\"", s.replace('"', "\"\""))
            } else {
                s.to_string()
            }
        };
        let mut out = String::from(
            "word,phonetic,meaning,example,exampleZh,source,status,due,interval,ease,reps,lapses,episodeId\n",
        );
        for v in &self.library.study().vocab {
            let due = if v.due > 0 {
                let (y, m, d) = mt_core::study::ymd(v.due);
                format!("{y:04}-{m:02}-{d:02}")
            } else {
                String::new()
            };
            let row = [
                v.word.clone(),
                v.phonetic.clone(),
                v.meaning.clone(),
                v.example.clone(),
                v.example_zh.clone(),
                v.source.clone(),
                v.status.clone(),
                due,
                format!("{}", v.interval),
                format!("{}", v.ease),
                v.reps.to_string(),
                v.lapses.to_string(),
                v.episode_id.clone(),
            ]
            .map(|s| cell(&s))
            .join(",");
            out.push_str(&row);
            out.push('\n');
        }
        out
    }

    // ——————————————————————— 渲染 ———————————————————————
}
