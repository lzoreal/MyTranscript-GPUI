//! 本地 MCP（Model Context Protocol）服务器核心逻辑：JSON-RPC 2.0 over stdio。
//!
//! 只做协议解析与工具调度；真正的数据读写由 [`McpBackend`] 实现（桌面端读
//! `state.json` / 文字稿缓存，也可以接内存假实现单测）。
//!
//! 面向外部 AI 客户端的工具：
//! - `list_subscriptions`：已订阅节目
//! - `search_transcripts`：跨集检索原话（带时间戳）
//! - `get_episode`：单集元信息
//! - `get_transcript`：某集的文字稿（可按时间窗截取）
//! - `get_notes`：摘录本 + 笔记
//! - `add_excerpt`：把一段话收进摘录本（投递到应用动作队列）
//! - `play_episode`：让桌面端播放某集（投递到应用动作队列）

use serde_json::{Value, json};
use std::collections::{HashMap, HashSet};

use crate::crossask::{self, CorpusEp};
use crate::models::Episode;

/// MCP 协议版本（与主流客户端协商的稳定版）。
pub const PROTOCOL_VERSION: &str = "2024-11-05";

/// 生成可直接粘贴进主流 MCP 客户端（Claude Desktop / Cursor / Cherry Studio 等）
/// 的 stdio 配置片段：`command` 指向本机 `mcp.exe`，反斜杠由 serde_json 正确转义。
pub fn client_config(command: &str) -> String {
    let cfg = json!({
        "mcpServers": {
            "mytranscript": {
                "command": command,
                "args": []
            }
        }
    });
    serde_json::to_string_pretty(&cfg).unwrap_or_default()
}

/// 后端能力：宿主（stdio bin / 测试）实现这些方法。
pub trait McpBackend {
    fn list_subscriptions(&self) -> Value;
    fn search_transcripts(&self, query: &str, episode: Option<&str>, limit: usize) -> Value;
    fn get_episode(&self, id: &str) -> Option<Value>;
    fn get_transcript(&self, id: &str, start: Option<f64>, end: Option<f64>) -> Option<Value>;
    fn get_notes(&self, limit: usize) -> Value;
    fn add_excerpt(&mut self, episode: &str, at: f64, text: &str) -> Result<Value, String>;
    fn play_episode(&mut self, episode: &str) -> Result<Value, String>;
}

/// 工具清单（`tools/list` 返回的 `tools` 数组）。
pub fn tool_defs() -> Value {
    json!([
        {
            "name": "list_subscriptions",
            "description": "列出已订阅的播客节目（slug、名称、单集数）",
            "inputSchema": { "type": "object", "properties": {} }
        },
        {
            "name": "search_transcripts",
            "description": "在已缓存文字稿里跨集检索原话，返回带节目/单集/时间戳的命中",
            "inputSchema": {
                "type": "object",
                "properties": {
                    "query": { "type": "string", "description": "关键词或整句" },
                    "episode": { "type": "string", "description": "可选：限定单集 id" },
                    "limit": { "type": "integer", "description": "最多几条，默认 8" }
                },
                "required": ["query"]
            }
        },
        {
            "name": "get_episode",
            "description": "查一集的基本信息（标题、节目、时长、简介、是否有文字稿）",
            "inputSchema": {
                "type": "object",
                "properties": { "id": { "type": "string" } },
                "required": ["id"]
            }
        },
        {
            "name": "get_transcript",
            "description": "取一集的文字稿句子（可用 start/end 秒数截取时间窗）",
            "inputSchema": {
                "type": "object",
                "properties": {
                    "id": { "type": "string" },
                    "start": { "type": "number" },
                    "end": { "type": "number" }
                },
                "required": ["id"]
            }
        },
        {
            "name": "get_notes",
            "description": "列出摘录本与笔记",
            "inputSchema": {
                "type": "object",
                "properties": { "limit": { "type": "integer", "description": "默认 30" } }
            }
        },
        {
            "name": "add_excerpt",
            "description": "把某集某时间点的一段话收进桌面端摘录本（桌面端运行时会落盘）",
            "inputSchema": {
                "type": "object",
                "properties": {
                    "episode": { "type": "string" },
                    "at": { "type": "number", "description": "秒" },
                    "text": { "type": "string" }
                },
                "required": ["episode", "at"]
            }
        },
        {
            "name": "play_episode",
            "description": "让桌面端切到并播放指定单集（桌面端运行时会执行）",
            "inputSchema": {
                "type": "object",
                "properties": { "episode": { "type": "string" } },
                "required": ["episode"]
            }
        }
    ])
}

/// 跨集检索公共实现：从单集目录 + 文字稿表构建语料并返回 JSON 数组。
pub fn search_json(
    episodes: &[Episode],
    transcripts: &HashMap<String, Vec<(f64, f64, String, String)>>,
    query: &str,
    episode: Option<&str>,
    limit: usize,
) -> Value {
    let mut corpus: Vec<CorpusEp> = Vec::new();
    let mut seen: HashSet<&str> = HashSet::new();
    for ep in episodes {
        if let Some(filter) = episode
            && ep.id != filter
        {
            continue;
        }
        let Some(cues) = transcripts.get(&ep.id) else {
            continue;
        };
        if cues.is_empty() || !seen.insert(ep.id.as_str()) {
            continue;
        }
        corpus.push(CorpusEp {
            id: ep.id.clone(),
            show: ep.show.clone(),
            title: ep.title.clone(),
            cues: cues.clone(),
        });
    }
    let hits = crossask::search_library(&corpus, query, limit);
    Value::Array(
        hits.into_iter()
            .map(|h| {
                json!({
                    "episode": h.ep,
                    "show": h.show,
                    "title": h.title,
                    "start": h.start,
                    "clock": crate::ask::clock_label(h.start),
                    "text": h.text,
                    "zh": h.zh,
                    "score": h.score,
                })
            })
            .collect(),
    )
}

/// 成功的结果响应。
fn ok(id: Value, result: Value) -> String {
    json!({ "jsonrpc": "2.0", "id": id, "result": result }).to_string()
}

/// 失败的错误响应。
fn err(id: Value, code: i64, message: &str) -> String {
    json!({ "jsonrpc": "2.0", "id": id, "error": { "code": code, "message": message } }).to_string()
}

/// 工具调用结果：包成 MCP `content: [{type:"text", text}]`。
fn tool_ok(id: Value, value: Value) -> String {
    let text = serde_json::to_string(&value).unwrap_or_else(|_| "null".into());
    ok(id, json!({ "content": [{ "type": "text", "text": text }] }))
}

/// 工具调用失败（业务错误，按 MCP 约定放在 `result.isError`）。
fn tool_err(id: Value, msg: &str) -> String {
    ok(
        id,
        json!({
            "content": [{ "type": "text", "text": msg }],
            "isError": true
        }),
    )
}

/// 处理一行 JSON-RPC 请求。通知（无 `id`）返回 `None`；其余返回要写回 stdout 的单行 JSON。
pub fn handle_line(line: &str, be: &mut dyn McpBackend) -> Option<String> {
    let line = line.trim();
    if line.is_empty() {
        return None;
    }
    let req: Value = match serde_json::from_str(line) {
        Ok(v) => v,
        Err(e) => return Some(err(Value::Null, -32700, &format!("Parse error: {e}"))),
    };
    let id = req.get("id").cloned();
    let method = req.get("method").and_then(|m| m.as_str()).unwrap_or("");
    // 通知不回包
    let id = id?;
    match method {
        "initialize" => Some(ok(
            id,
            json!({
                "protocolVersion": PROTOCOL_VERSION,
                "capabilities": { "tools": {} },
                "serverInfo": { "name": "mytranscript", "version": env!("CARGO_PKG_VERSION") }
            }),
        )),
        "ping" => Some(ok(id, json!({}))),
        "tools/list" => Some(ok(id, json!({ "tools": tool_defs() }))),
        "tools/call" => Some(handle_call(id, req.get("params"), be)),
        other => Some(err(id, -32601, &format!("Method not found: {other}"))),
    }
}

fn handle_call(id: Value, params: Option<&Value>, be: &mut dyn McpBackend) -> String {
    let Some(params) = params else {
        return tool_err(id, "缺少 params");
    };
    let name = params.get("name").and_then(|v| v.as_str()).unwrap_or("");
    let args = params
        .get("arguments")
        .cloned()
        .unwrap_or_else(|| json!({}));
    let arg_str = |k: &str| -> Option<String> {
        args.get(k)
            .and_then(|v| v.as_str())
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty())
    };
    let arg_f64 = |k: &str| -> Option<f64> { args.get(k).and_then(|v| v.as_f64()) };
    let limit = args
        .get("limit")
        .and_then(|v| v.as_u64())
        .map(|n| n.clamp(1, 100) as usize)
        .unwrap_or(8);
    match name {
        "list_subscriptions" => tool_ok(id, be.list_subscriptions()),
        "search_transcripts" => {
            let Some(q) = arg_str("query") else {
                return tool_err(id, "缺少 query");
            };
            let ep = arg_str("episode");
            tool_ok(id, be.search_transcripts(&q, ep.as_deref(), limit))
        }
        "get_episode" => {
            let Some(ep_id) = arg_str("id") else {
                return tool_err(id, "缺少 id");
            };
            match be.get_episode(&ep_id) {
                Some(v) => tool_ok(id, v),
                None => tool_err(id, &format!("找不到单集 {ep_id}")),
            }
        }
        "get_transcript" => {
            let Some(ep_id) = arg_str("id") else {
                return tool_err(id, "缺少 id");
            };
            match be.get_transcript(&ep_id, arg_f64("start"), arg_f64("end")) {
                Some(v) => tool_ok(id, v),
                None => tool_err(id, &format!("单集 {ep_id} 还没有文字稿")),
            }
        }
        "get_notes" => tool_ok(id, be.get_notes(limit.max(30))),
        "add_excerpt" => {
            let Some(ep_id) = arg_str("episode") else {
                return tool_err(id, "缺少 episode");
            };
            let at = arg_f64("at").unwrap_or(0.).max(0.);
            let text = arg_str("text").unwrap_or_default();
            match be.add_excerpt(&ep_id, at, &text) {
                Ok(v) => tool_ok(id, v),
                Err(e) => tool_err(id, &e),
            }
        }
        "play_episode" => {
            let Some(ep_id) = arg_str("episode") else {
                return tool_err(id, "缺少 episode");
            };
            match be.play_episode(&ep_id) {
                Ok(v) => tool_ok(id, v),
                Err(e) => tool_err(id, &e),
            }
        }
        other => tool_err(id, &format!("未知工具：{other}")),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    struct Fake {
        played: Vec<String>,
        excerpts: Vec<(String, f64, String)>,
    }

    impl McpBackend for Fake {
        fn list_subscriptions(&self) -> Value {
            json!([{ "slug": "s1", "show": "节目一", "episodes": 2 }])
        }
        fn search_transcripts(&self, query: &str, episode: Option<&str>, limit: usize) -> Value {
            json!([{ "query": query, "episode": episode, "limit": limit }])
        }
        fn get_episode(&self, id: &str) -> Option<Value> {
            (id == "a").then(|| json!({ "id": "a", "title": "第一集" }))
        }
        fn get_transcript(&self, id: &str, start: Option<f64>, end: Option<f64>) -> Option<Value> {
            (id == "a").then(|| json!({ "id": "a", "start": start, "end": end, "cues": [] }))
        }
        fn get_notes(&self, limit: usize) -> Value {
            json!({ "limit": limit, "notes": [], "excerpts": [] })
        }
        fn add_excerpt(&mut self, episode: &str, at: f64, text: &str) -> Result<Value, String> {
            self.excerpts.push((episode.into(), at, text.into()));
            Ok(json!({ "queued": "add_excerpt" }))
        }
        fn play_episode(&mut self, episode: &str) -> Result<Value, String> {
            self.played.push(episode.into());
            Ok(json!({ "queued": "play_episode" }))
        }
    }

    fn rpc(line: Value) -> Option<Value> {
        let mut be = Fake {
            played: vec![],
            excerpts: vec![],
        };
        handle_line(&line.to_string(), &mut be).map(|s| serde_json::from_str(&s).unwrap())
    }

    #[test]
    fn initialize_list_and_notifications() {
        let r = rpc(json!({"jsonrpc":"2.0","id":1,"method":"initialize","params":{}})).unwrap();
        assert_eq!(r["result"]["protocolVersion"], PROTOCOL_VERSION);
        assert!(r["result"]["capabilities"]["tools"].is_object());
        // 通知不回包
        assert!(rpc(json!({"jsonrpc":"2.0","method":"notifications/initialized"})).is_none());
        let list = rpc(json!({"jsonrpc":"2.0","id":2,"method":"tools/list"})).unwrap();
        let names: Vec<&str> = list["result"]["tools"]
            .as_array()
            .unwrap()
            .iter()
            .map(|t| t["name"].as_str().unwrap())
            .collect();
        for n in [
            "list_subscriptions",
            "search_transcripts",
            "get_episode",
            "get_notes",
            "add_excerpt",
            "play_episode",
        ] {
            assert!(names.contains(&n), "缺工具 {n}");
        }
        // 未知方法 / 坏 JSON
        let e = rpc(json!({"jsonrpc":"2.0","id":3,"method":"nope"})).unwrap();
        assert_eq!(e["error"]["code"], -32601);
        let mut be = Fake {
            played: vec![],
            excerpts: vec![],
        };
        let bad: Value = serde_json::from_str(&handle_line("{oops", &mut be).unwrap()).unwrap();
        assert_eq!(bad["error"]["code"], -32700);
    }

    #[test]
    fn dispatches_tools_and_errors() {
        let ok = rpc(json!({
            "jsonrpc":"2.0","id":1,"method":"tools/call",
            "params":{"name":"search_transcripts","arguments":{"query":"rust","limit":500}}
        }))
        .unwrap();
        let text = ok["result"]["content"][0]["text"].as_str().unwrap();
        let inner: Value = serde_json::from_str(text).unwrap();
        assert_eq!(inner[0]["query"], "rust");
        assert_eq!(inner[0]["limit"], 100, "limit 夹到 1..=100");

        // 找不到单集 → isError
        let miss = rpc(json!({
            "jsonrpc":"2.0","id":2,"method":"tools/call",
            "params":{"name":"get_episode","arguments":{"id":"zzz"}}
        }))
        .unwrap();
        assert_eq!(miss["result"]["isError"], true);

        // 缺少参数 → isError
        let noq = rpc(json!({
            "jsonrpc":"2.0","id":3,"method":"tools/call",
            "params":{"name":"search_transcripts","arguments":{}}
        }))
        .unwrap();
        assert_eq!(noq["result"]["isError"], true);

        // 写动作真的进后端
        let mut be = Fake {
            played: vec![],
            excerpts: vec![],
        };
        let r1 = handle_line(
            &json!({"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"add_excerpt","arguments":{"episode":"a","at":12.5,"text":"金句"}}}).to_string(),
            &mut be,
        )
        .unwrap();
        assert!(r1.contains("add_excerpt"));
        let r2 = handle_line(
            &json!({"jsonrpc":"2.0","id":5,"method":"tools/call","params":{"name":"play_episode","arguments":{"episode":"a"}}}).to_string(),
            &mut be,
        )
        .unwrap();
        assert!(r2.contains("play_episode"));
        assert_eq!(be.excerpts, vec![("a".into(), 12.5, "金句".into())]);
        assert_eq!(be.played, vec!["a".to_string()]);
    }

    #[test]
    fn search_json_filters_by_episode_and_missing_transcripts() {
        use crate::models::Episode;
        let mk = |id: &str, show: &str| Episode {
            id: id.into(),
            show: show.into(),
            slug: "s".into(),
            title: format!("{show}集"),
            date: String::new(),
            stamp: (2026, 1, 1),
            seconds: 100,
            desc: String::new(),
            audio_url: String::new(),
            transcript_url: String::new(),
            persons: vec![],
            video_url: String::new(),
            alternates: vec![],
            chapters: vec![],
            chapters_url: String::new(),
        };
        let eps = vec![mk("a", "甲"), mk("b", "乙"), mk("c", "丙")];
        let mut tr: HashMap<String, Vec<(f64, f64, String, String)>> = HashMap::new();
        tr.insert(
            "a".into(),
            vec![(5., 9., "Rust 很香".into(), String::new())],
        );
        tr.insert(
            "b".into(),
            vec![(20., 25., "也聊 rust".into(), String::new())],
        );
        // c 没有文字稿 → 不参与
        let all = search_json(&eps, &tr, "rust", None, 10);
        assert_eq!(all.as_array().unwrap().len(), 2);
        let one = search_json(&eps, &tr, "rust", Some("b"), 10);
        assert_eq!(one.as_array().unwrap().len(), 1);
        assert_eq!(one[0]["episode"], "b");
        assert_eq!(one[0]["clock"], "0:20");
        assert_eq!(one[0]["show"], "乙");
    }

    #[test]
    fn client_config_escapes_windows_command_path() {
        let cfg = client_config(r"D:\gpui-target\debug\mcp.exe");
        assert!(cfg.contains(r#""command": "D:\\gpui-target\\debug\\mcp.exe""#));
        let v: Value = serde_json::from_str(&cfg).unwrap();
        assert_eq!(
            v["mcpServers"]["mytranscript"]["command"],
            r"D:\gpui-target\debug\mcp.exe"
        );
        assert_eq!(v["mcpServers"]["mytranscript"]["args"], json!([]));
    }
}
