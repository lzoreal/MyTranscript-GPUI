//! 远程章节：`podcast:chapters` URL 的异步拉取。
//!
//! feed 里只有 URL 时 `Episode.chapters` 为空，`chapters()` 会读运行时的
//! `remote_chapters` 缓存。这里负责发起去重（同一集同一 URL 只拉一次）、
//! 后台 HTTP 读取（限 512 KB）和结果回填；纯 JSON 解析在 `mt_core::chapters`。

use crate::app::*;
use crate::data::Episode;
use mt_core::models::Chapter;
use std::io::Read;

impl AppState {
    pub(crate) fn load_chapters_for(&mut self, ep: &Episode) {
        let url = ep.chapters_url.trim();
        if url.is_empty() || !ep.chapters.is_empty() || self.rt.no_chapters() {
            return;
        }
        if self.rt.has_remote_chapters(&ep.id, url) {
            return;
        }
        // 先占位，防止同一集多次 load_doc_for 重复起线程
        self.rt
            .set_remote_chapters(ep.id.clone(), url.to_string(), Vec::new());
        let tx = self.rt.bus().sender();
        let id = ep.id.clone();
        let url = url.to_string();
        let id_bg = id.clone();
        let url_bg = url.clone();
        let ok = crate::task::spawn("chapters-url", move || {
            let res = (|| -> Result<Vec<Chapter>, String> {
                crate::net::validate_url(&url_bg)?;
                let agent = ureq::AgentBuilder::new()
                    .timeout(std::time::Duration::from_secs(15))
                    .user_agent("MyTranscript/0.1")
                    .build();
                let resp = agent.get(&url_bg).call().map_err(|e| e.to_string())?;
                let mut raw = String::new();
                resp.into_reader()
                    .take(512 * 1024)
                    .read_to_string(&mut raw)
                    .map_err(|e| e.to_string())?;
                let list = mt_core::chapters::parse_chapters_json(&raw);
                if list.is_empty() {
                    Err("返回里没有可用章节".into())
                } else {
                    Ok(list)
                }
            })();
            let _ = tx.send(crate::events::AppEvent::Chapters {
                ep: id_bg,
                url: url_bg,
                res,
            });
        });
        if !ok {
            self.rt.fail_remote_chapters(&id, &url);
        }
    }

    pub(crate) fn chapters_msg(
        &mut self,
        ep: String,
        url: String,
        res: Result<Vec<Chapter>, String>,
    ) -> bool {
        match res {
            Ok(list) => {
                crate::log_info!("chapters", "远程章节 {ep} · {} 条", list.len());
                self.rt.set_remote_chapters(ep, url, list);
            }
            Err(e) => {
                crate::log_warn!("chapters", "远程章节失败 {url}：{e}");
                // 撤掉加载占位，下次进入/重播这一集还能再试
                self.rt.fail_remote_chapters(&ep, &url);
            }
        }
        true
    }
}
