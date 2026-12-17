//! 阅读排版面板「实验数据」导入 / 还原（对齐真壳 `importExperimentFile` / `restoreExperiment`）。

use crate::app::AppState;
use gpui::Context;

impl AppState {
    pub(crate) fn import_experiment_path(
        &mut self,
        path: &std::path::Path,
        cx: &mut Context<Self>,
    ) {
        let name = path
            .file_name()
            .map(|s| s.to_string_lossy().to_string())
            .unwrap_or_else(|| "实验数据".into());
        let ext = path
            .extension()
            .map(|s| s.to_string_lossy().to_ascii_lowercase())
            .unwrap_or_default();
        if !matches!(ext.as_str(), "json" | "vtt") {
            let msg = "请选择 .json 或 .vtt 文件".to_string();
            *self.ui.type_note_mut() = msg.clone();
            *self.ui.type_note_kind_mut() = 2;
            self.toast(msg, cx);
            cx.notify();
            return;
        }
        if std::fs::metadata(path).map(|m| m.len()).unwrap_or(0) > 32 * 1024 * 1024 {
            let msg = "文件过大（超过 32MB）".to_string();
            *self.ui.type_note_mut() = format!("导入失败：{msg}");
            *self.ui.type_note_kind_mut() = 2;
            self.toast(msg, cx);
            cx.notify();
            return;
        }
        let raw = match std::fs::read_to_string(path) {
            Ok(r) => r,
            Err(e) => {
                let msg = format!("读取失败：{e}");
                *self.ui.type_note_mut() = format!("导入失败：{msg}");
                *self.ui.type_note_kind_mut() = 2;
                self.toast(msg, cx);
                cx.notify();
                return;
            }
        };
        let base = self
            .rt
            .doc_base()
            .clone()
            .or_else(|| self.rt.doc().as_ref().cloned());
        match crate::transcript::import_experiment(&raw, &name, base.as_ref()) {
            Ok(doc) => {
                let cur_doc = self.rt.doc().as_ref().cloned();
                if self.rt.doc_base().is_none() {
                    *self.rt.doc_base_mut() = cur_doc;
                }
                let ep_id = self.current_episode().map(|e| e.id.clone()).or_else(|| {
                    let f = self.rt.doc_for().clone();
                    (!f.is_empty()).then_some(f)
                });
                if let Some(id) = ep_id {
                    *self.rt.doc_for_mut() = id.clone();
                    if !doc.cues.is_empty() {
                        self.library.indexed_mut().insert(id);
                    }
                }
                let n = doc.cues.len();
                let zh = doc.cues.iter().filter(|c| c.zh.is_some()).count();
                *self.rt.doc_mut() = Some(doc);
                let note = format!(
                    "已导入 {name} · {n} 段{}",
                    if zh > 0 { " · 含中文" } else { "" }
                );
                *self.ui.type_note_mut() = note;
                *self.ui.type_note_kind_mut() = 1;
                self.toast(format!("已导入实验数据：{name} · {n} 段"), cx);
                cx.notify();
            }
            Err(e) => {
                *self.ui.type_note_mut() = format!("导入失败：{e}");
                *self.ui.type_note_kind_mut() = 2;
                self.toast(format!("实验数据导入失败：{e}"), cx);
                cx.notify();
            }
        }
    }

    pub(crate) fn restore_experiment(&mut self, cx: &mut Context<Self>) {
        let Some(base) = self.rt.doc_base_mut().take() else {
            return;
        };
        *self.rt.doc_mut() = Some(base);
        *self.ui.type_note_mut() =
            "timings sidecar、实验包 JSON，或本地 .vtt；也可直接拖进正文。".to_string();
        *self.ui.type_note_kind_mut() = 0;
        self.toast("已还原剧集数据", cx);
        cx.notify();
    }
}
