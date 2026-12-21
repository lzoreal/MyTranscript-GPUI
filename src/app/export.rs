//! 设置页本地数据导出：只在 app 状态机层起后台任务，写盘走 `store` IO 边界。

use crate::app::*;
use crate::events::AppEvent;

impl AppState {
    /// 导出本地数据 JSON（后台写盘；页面渲染/回调只调用这个状态机方法）。
    pub fn export_saved_json(&mut self, cx: &mut Context<Self>) {
        self.save();
        let saved = self.rt.saved().clone();
        let dst = crate::store::dir().join("export.json");
        let tx = self.rt.bus().sender();
        let out = dst.clone();
        let ok = crate::task::spawn("export-json", move || {
            let res = crate::store::export_json_to(&saved, &out).map(|()| out);
            let _ = tx.send(AppEvent::DataExport(res));
        });
        if ok {
            self.toast("正在导出 JSON…", cx);
        } else {
            self.toast("起后台导出线程失败，请重试", cx);
        }
    }

    /// 导出 CSV（真壳 `studyExportCsv`）：存到存档目录 `exports/`，文件名同真壳。
    /// 写盘统一走 `store::write_text_file` 的原子写，播放器层只发意图。
    pub fn study_export(&mut self, cx: &mut Context<Self>) {
        if self.library.study().vocab.is_empty() {
            self.toast("生词本还是空的。".to_string(), cx);
            return;
        }
        let (y, m, d) = mt_core::study::ymd(crate::word::now_ms());
        let path = crate::store::dir()
            .join("exports")
            .join(format!("myt-study-vocab-{y:04}-{m:02}-{d:02}.csv"));
        let csv = self.study_csv();
        match crate::store::write_text_file(&path, &csv) {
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
}
