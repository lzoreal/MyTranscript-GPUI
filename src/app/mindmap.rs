//! 单集思维导图：数据装配（章节 + 文字稿 → MindMap）与 SVG 导出。

use crate::app::*;
use mt_core::mindmap::{self, MindMap};

impl AppState {
    /// 当前集的导图数据：有章节用章节，否则文字稿等分段；关键句优先中文译文。
    pub fn mindmap_data(&self) -> MindMap {
        let title = self
            .current_episode()
            .map(|e| e.title.clone())
            .unwrap_or_default();
        let chapters = self.chapters();
        let cues: Vec<(f64, String)> = self
            .cues_ref()
            .iter()
            .map(|c| {
                let text =
                    c.zh.as_deref()
                        .filter(|z| !z.trim().is_empty())
                        .unwrap_or(c.en.as_str())
                        .to_string();
                (c.t, text)
            })
            .collect();
        mindmap::build(&title, &chapters, &cues)
    }

    /// 复制当前集导图为 Markdown 大纲（粘进笔记 / Obsidian / 大纲工具）。
    pub fn mindmap_copy_md(&mut self, cx: &mut Context<Self>) {
        let map = self.mindmap_data();
        if map.branches.is_empty() {
            self.toast("这一集还没有章节或文字稿，没得复制", cx);
            return;
        }
        let md = mindmap::to_markdown(&map);
        crate::app::copy_to_clipboard(&md);
        self.toast("已复制思维导图 Markdown 大纲", cx);
    }

    /// 导出当前集思维导图为 SVG（写到工作目录 `out/mindmap-<集id>.svg`）。
    pub fn mindmap_export(&mut self, cx: &mut Context<Self>) {
        let map = self.mindmap_data();
        if map.branches.is_empty() {
            self.toast("这一集还没有章节或文字稿，导不出导图", cx);
            return;
        }
        let id = self
            .current_episode()
            .map(|e| e.id.clone())
            .unwrap_or_else(|| "episode".into());
        let safe: String = id
            .chars()
            .map(|c| {
                if c.is_ascii_alphanumeric() || c == '-' || c == '_' {
                    c
                } else {
                    '_'
                }
            })
            .collect();
        let dir = std::env::current_dir()
            .unwrap_or_else(|_| std::path::PathBuf::from("."))
            .join("out");
        if let Err(e) = std::fs::create_dir_all(&dir) {
            self.toast(format!("建导出目录失败：{e}"), cx);
            return;
        }
        let path = dir.join(format!("mindmap-{safe}.svg"));
        match std::fs::write(&path, mindmap::to_svg(&map)) {
            Ok(_) => self.toast(format!("已导出导图：{}", path.display()), cx),
            Err(e) => self.toast(format!("导出失败：{e}"), cx),
        }
        cx.notify();
    }
}
