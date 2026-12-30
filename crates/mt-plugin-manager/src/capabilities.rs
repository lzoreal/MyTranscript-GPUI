//! 共享的业务能力域快照提供者。
//!
//! 主程序把当前真实书库 / 转写 / 播放器 / 设置 / 笔记同步进 [`SnapshotCapabilityProvider`]，
//! 插件宿主调用 `HostCapabilityProvider::call` 时读取快照；写操作既更新快照，也进入
//! 待处理命令队列，由 UI 线程在下一次 tick 消费并落实到主程序状态。

use std::collections::VecDeque;
use std::sync::Mutex;
use std::sync::RwLock;

use mt_plugin_protocol::host_methods;
use serde_json::{Map, Value, json};

use crate::manager::HostCapabilityProvider;

/// 插件发起、等待主程序 UI 线程落实的一次写操作。
#[derive(Debug, Clone, PartialEq)]
pub struct CapabilityCommand {
    pub plugin_id: String,
    pub method: String,
    pub params: Value,
}

#[derive(Debug, Default)]
struct CapabilityState {
    library: Value,
    transcripts: Map<String, Value>,
    player: Value,
    settings: Map<String, Value>,
    notes: Map<String, Value>,
}

/// 线程安全的能力域快照 + 写命令队列。
pub struct SnapshotCapabilityProvider {
    state: RwLock<CapabilityState>,
    commands: Mutex<VecDeque<CapabilityCommand>>,
    max_commands: usize,
}

impl std::fmt::Debug for SnapshotCapabilityProvider {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("SnapshotCapabilityProvider").finish()
    }
}

impl Default for SnapshotCapabilityProvider {
    fn default() -> Self {
        Self::new()
    }
}

impl SnapshotCapabilityProvider {
    pub fn new() -> Self {
        Self {
            state: RwLock::new(CapabilityState {
                library: json!({ "shows": [], "episodes": [] }),
                transcripts: Map::new(),
                player: json!({ "playing": false }),
                settings: Map::new(),
                notes: Map::new(),
            }),
            commands: Mutex::new(VecDeque::new()),
            max_commands: 256,
        }
    }

    /// 替换书库快照：`{ "shows": [...], "episodes": [...] }`。
    pub fn set_library(&self, value: Value) {
        if let Ok(mut state) = self.state.write() {
            state.library = value;
        }
    }

    /// 写入 / 移除某集文字稿快照。
    pub fn set_transcript(&self, episode_id: &str, value: Option<Value>) {
        if let Ok(mut state) = self.state.write() {
            match value {
                Some(value) => {
                    state.transcripts.insert(episode_id.to_string(), value);
                }
                None => {
                    state.transcripts.remove(episode_id);
                }
            }
        }
    }

    pub fn set_player_state(&self, value: Value) {
        if let Ok(mut state) = self.state.write() {
            state.player = value;
        }
    }

    pub fn set_settings(&self, values: Map<String, Value>) {
        if let Ok(mut state) = self.state.write() {
            state.settings = values;
        }
    }

    pub fn set_settings_value(&self, key: &str, value: Option<Value>) {
        if let Ok(mut state) = self.state.write() {
            match value {
                Some(value) => {
                    state.settings.insert(key.to_string(), value);
                }
                None => {
                    state.settings.remove(key);
                }
            }
        }
    }

    pub fn set_notes(&self, notes: Vec<Value>) {
        if let Ok(mut state) = self.state.write() {
            state.notes.clear();
            for (index, note) in notes.into_iter().enumerate() {
                let id = note
                    .get("id")
                    .and_then(Value::as_str)
                    .filter(|id| !id.is_empty())
                    .map(str::to_string)
                    .unwrap_or_else(|| format!("note-{index}"));
                state.notes.insert(id, note);
            }
        }
    }

    /// 取出并清空待 UI 线程处理的写命令。
    pub fn drain_commands(&self) -> Vec<CapabilityCommand> {
        self.commands
            .lock()
            .map(|mut queue| queue.drain(..).collect())
            .unwrap_or_default()
    }

    fn enqueue(&self, plugin_id: &str, method: &str, params: &Value) {
        if let Ok(mut queue) = self.commands.lock() {
            if queue.len() >= self.max_commands {
                queue.pop_front();
            }
            queue.push_back(CapabilityCommand {
                plugin_id: plugin_id.to_string(),
                method: method.to_string(),
                params: params.clone(),
            });
        }
    }
}

fn string_param<'a>(params: &'a Value, key: &str) -> Result<&'a str, String> {
    params
        .get(key)
        .and_then(Value::as_str)
        .filter(|value| !value.trim().is_empty())
        .ok_or_else(|| format!("缺少参数 {key}"))
}

fn merge_patch(target: &mut Value, patch: &Value) {
    if let (Some(target_map), Some(patch_map)) = (target.as_object_mut(), patch.as_object()) {
        for (key, value) in patch_map {
            target_map.insert(key.clone(), value.clone());
        }
    }
}

impl HostCapabilityProvider for SnapshotCapabilityProvider {
    fn call(&self, plugin_id: &str, method: &str, params: &Value) -> Result<Value, String> {
        match method {
            host_methods::LIBRARY_LIST => {
                let state = self
                    .state
                    .read()
                    .map_err(|_| "书库快照锁异常".to_string())?;
                let shows = state
                    .library
                    .get("shows")
                    .and_then(Value::as_array)
                    .cloned()
                    .unwrap_or_default();
                let mut episodes = state
                    .library
                    .get("episodes")
                    .and_then(Value::as_array)
                    .cloned()
                    .unwrap_or_default();
                if let Some(show_id) = params.get("showId").and_then(Value::as_str) {
                    episodes.retain(|episode| {
                        episode.get("show").and_then(Value::as_str) == Some(show_id)
                            || episode.get("showId").and_then(Value::as_str) == Some(show_id)
                    });
                }
                if let Some(query) = params.get("query").and_then(Value::as_str) {
                    let needle = query.trim().to_lowercase();
                    if !needle.is_empty() {
                        episodes.retain(|episode| {
                            episode
                                .get("title")
                                .and_then(Value::as_str)
                                .is_some_and(|title| title.to_lowercase().contains(&needle))
                        });
                    }
                }
                let total = episodes.len();
                let limit = params
                    .get("limit")
                    .and_then(Value::as_u64)
                    .map(|v| v.min(500) as usize)
                    .unwrap_or(200);
                let offset = params.get("offset").and_then(Value::as_u64).unwrap_or(0) as usize;
                let episodes: Vec<Value> = episodes.into_iter().skip(offset).take(limit).collect();
                Ok(json!({
                    "shows": shows,
                    "episodes": episodes,
                    "totalEpisodes": total,
                    "offset": offset,
                }))
            }
            host_methods::LIBRARY_GET => {
                let id = string_param(params, "id")?;
                let state = self
                    .state
                    .read()
                    .map_err(|_| "书库快照锁异常".to_string())?;
                let show = state
                    .library
                    .get("shows")
                    .and_then(Value::as_array)
                    .and_then(|shows| {
                        shows.iter().find(|show| {
                            show.get("slug").and_then(Value::as_str) == Some(id)
                                || show.get("id").and_then(Value::as_str) == Some(id)
                        })
                    })
                    .cloned();
                let episode = state
                    .library
                    .get("episodes")
                    .and_then(Value::as_array)
                    .and_then(|episodes| {
                        episodes
                            .iter()
                            .find(|episode| episode.get("id").and_then(Value::as_str) == Some(id))
                    })
                    .cloned();
                if show.is_none() && episode.is_none() {
                    return Err(format!("未找到书库条目：{id}"));
                }
                Ok(json!({ "show": show, "episode": episode }))
            }
            host_methods::LIBRARY_UPDATE => {
                let id = string_param(params, "id")?;
                let patch = params.get("patch").cloned().unwrap_or(Value::Null);
                if !patch.is_object() {
                    return Err("library.update 的 patch 必须是对象".to_string());
                }
                let mut state = self
                    .state
                    .write()
                    .map_err(|_| "书库快照锁异常".to_string())?;
                let mut found = false;
                for key in ["episodes", "shows"] {
                    if let Some(list) = state.library.get_mut(key).and_then(Value::as_array_mut) {
                        for item in list.iter_mut() {
                            let matches = item.get("id").and_then(Value::as_str) == Some(id)
                                || item.get("slug").and_then(Value::as_str) == Some(id);
                            if matches {
                                merge_patch(item, &patch);
                                found = true;
                                break;
                            }
                        }
                    }
                    if found {
                        break;
                    }
                }
                if !found {
                    return Err(format!("未找到书库条目：{id}"));
                }
                drop(state);
                self.enqueue(plugin_id, method, params);
                Ok(json!({ "ok": true, "id": id }))
            }
            host_methods::TRANSCRIPT_GET => {
                let episode_id = string_param(params, "episodeId")?;
                let state = self
                    .state
                    .read()
                    .map_err(|_| "转写快照锁异常".to_string())?;
                Ok(state
                    .transcripts
                    .get(episode_id)
                    .cloned()
                    .unwrap_or(Value::Null))
            }
            host_methods::TRANSCRIPT_SET => {
                let episode_id = string_param(params, "episodeId")?.to_string();
                let data = params.get("data").cloned().unwrap_or(Value::Null);
                if let Ok(mut state) = self.state.write() {
                    state.transcripts.insert(episode_id.clone(), data);
                }
                self.enqueue(plugin_id, method, params);
                Ok(json!({ "ok": true, "episodeId": episode_id }))
            }
            host_methods::PLAYER_GET_STATE => {
                let state = self
                    .state
                    .read()
                    .map_err(|_| "播放器快照锁异常".to_string())?;
                Ok(state.player.clone())
            }
            host_methods::PLAYER_CONTROL => {
                let action = string_param(params, "action")?.to_string();
                if !matches!(
                    action.as_str(),
                    "play" | "pause" | "toggle" | "next" | "prev" | "stop" | "seek" | "volume"
                ) {
                    return Err(format!("不支持的播放器动作：{action}"));
                }
                self.enqueue(plugin_id, method, params);
                Ok(json!({ "ok": true, "action": action }))
            }
            host_methods::SETTINGS_GET => {
                let key = string_param(params, "key")?;
                let state = self
                    .state
                    .read()
                    .map_err(|_| "设置快照锁异常".to_string())?;
                Ok(state.settings.get(key).cloned().unwrap_or(Value::Null))
            }
            host_methods::SETTINGS_SET => {
                let key = string_param(params, "key")?.to_string();
                let value = params.get("value").cloned().unwrap_or(Value::Null);
                {
                    let mut state = self
                        .state
                        .write()
                        .map_err(|_| "设置快照锁异常".to_string())?;
                    state.settings.insert(key.clone(), value);
                }
                self.enqueue(plugin_id, method, params);
                Ok(json!({ "ok": true, "key": key }))
            }
            host_methods::NOTES_LIST => {
                let state = self
                    .state
                    .read()
                    .map_err(|_| "笔记快照锁异常".to_string())?;
                let episode_id = params.get("episodeId").and_then(Value::as_str);
                let notes: Vec<Value> = state
                    .notes
                    .values()
                    .filter(|note| match episode_id {
                        Some(id) if !id.is_empty() => {
                            note.get("episodeId").and_then(Value::as_str) == Some(id)
                        }
                        _ => true,
                    })
                    .cloned()
                    .collect();
                Ok(json!(notes))
            }
            host_methods::NOTES_GET => {
                let id = string_param(params, "id")?;
                let state = self
                    .state
                    .read()
                    .map_err(|_| "笔记快照锁异常".to_string())?;
                state
                    .notes
                    .get(id)
                    .cloned()
                    .ok_or_else(|| format!("未找到笔记：{id}"))
            }
            other => Err(format!("未知业务能力域方法：{other}")),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn serves_library_and_records_writes() {
        let provider = SnapshotCapabilityProvider::new();
        provider.set_library(json!({
            "shows": [{"slug": "demo", "name": "示例节目"}],
            "episodes": [{"id": "ep1", "show": "demo", "title": "第一集", "favorite": false}]
        }));
        let list = provider
            .call("p", host_methods::LIBRARY_LIST, &json!({"showId": "demo"}))
            .unwrap();
        assert_eq!(list["episodes"].as_array().unwrap().len(), 1);
        let got = provider
            .call("p", host_methods::LIBRARY_GET, &json!({"id": "ep1"}))
            .unwrap();
        assert_eq!(got["episode"]["title"], "第一集");
        provider
            .call(
                "p",
                host_methods::LIBRARY_UPDATE,
                &json!({"id": "ep1", "patch": {"favorite": true}}),
            )
            .unwrap();
        let got = provider
            .call("p", host_methods::LIBRARY_GET, &json!({"id": "ep1"}))
            .unwrap();
        assert_eq!(got["episode"]["favorite"], true);
        let commands = provider.drain_commands();
        assert_eq!(commands.len(), 1);
        assert_eq!(commands[0].method, host_methods::LIBRARY_UPDATE);
    }

    #[test]
    fn forwards_settings_player_transcript_notes() {
        let provider = SnapshotCapabilityProvider::new();
        provider.set_settings_value("speed", Some(json!(1.5)));
        assert_eq!(
            provider
                .call("p", host_methods::SETTINGS_GET, &json!({"key": "speed"}))
                .unwrap(),
            json!(1.5)
        );
        provider
            .call(
                "p",
                host_methods::SETTINGS_SET,
                &json!({"key": "speed", "value": 2.0}),
            )
            .unwrap();
        assert_eq!(
            provider
                .call("p", host_methods::SETTINGS_GET, &json!({"key": "speed"}))
                .unwrap(),
            json!(2.0)
        );
        provider.set_player_state(json!({"playing": true, "episodeId": "ep1"}));
        assert_eq!(
            provider
                .call("p", host_methods::PLAYER_GET_STATE, &json!({}))
                .unwrap()["playing"],
            true
        );
        assert!(
            provider
                .call(
                    "p",
                    host_methods::PLAYER_CONTROL,
                    &json!({"action": "bogus"})
                )
                .is_err()
        );
        provider
            .call(
                "p",
                host_methods::TRANSCRIPT_SET,
                &json!({"episodeId": "ep1", "data": {"lines": ["你好"]}}),
            )
            .unwrap();
        assert_eq!(
            provider
                .call(
                    "p",
                    host_methods::TRANSCRIPT_GET,
                    &json!({"episodeId": "ep1"})
                )
                .unwrap()["lines"][0],
            "你好"
        );
        provider.set_notes(vec![
            json!({"id": "n1", "episodeId": "ep1", "text": "笔记"}),
        ]);
        let notes = provider
            .call("p", host_methods::NOTES_LIST, &json!({"episodeId": "ep1"}))
            .unwrap();
        assert_eq!(notes.as_array().unwrap().len(), 1);
        assert_eq!(
            provider
                .call("p", host_methods::NOTES_GET, &json!({"id": "n1"}))
                .unwrap()["text"],
            "笔记"
        );
    }
}
