//! 插件宿主进程与主程序能力代理之间的版本化消息。
//!
//! 所有消息使用 JSON 传输；桌面端经命名管道 / stdio，Android 端经 Binder / 本地 socket，
//! 消息体完全一致。

use serde::{Deserialize, Serialize};
use serde_json::Value;

pub mod plugin_methods {
    pub const PLUGIN_LOAD: &str = "plugin.load";
    pub const PLUGIN_UNLOAD: &str = "plugin.unload";
    pub const PLUGIN_INVOKE: &str = "plugin.invoke";
    pub const HOST_PING: &str = "host.ping";
}

pub mod host_methods {
    pub const HTTP_REQUEST: &str = "http.request";
    pub const STORAGE_GET: &str = "storage.get";
    pub const STORAGE_SET: &str = "storage.set";
    pub const STORAGE_REMOVE: &str = "storage.remove";
    pub const CREDENTIALS_GET: &str = "credentials.get";
    pub const CREDENTIALS_SET: &str = "credentials.set";
    pub const CREDENTIALS_DELETE: &str = "credentials.delete";
    pub const EVENTS_SUBSCRIBE: &str = "events.subscribe";
    pub const LOG_WRITE: &str = "log.write";
    pub const STORAGE_SCHEMA_GET: &str = "storage.schema.get";
    pub const STORAGE_SCHEMA_SET: &str = "storage.schema.set";
    pub const LIBRARY_LIST: &str = "library.list";
    pub const LIBRARY_GET: &str = "library.get";
    pub const LIBRARY_UPDATE: &str = "library.update";
    pub const TRANSCRIPT_GET: &str = "transcript.get";
    pub const TRANSCRIPT_SET: &str = "transcript.set";
    pub const PLAYER_GET_STATE: &str = "player.getState";
    pub const PLAYER_CONTROL: &str = "player.control";
    pub const SETTINGS_GET: &str = "settings.get";
    pub const SETTINGS_SET: &str = "settings.set";
    pub const NOTES_LIST: &str = "notes.list";
    pub const NOTES_GET: &str = "notes.get";
}

pub mod error_codes {
    pub const INVALID_REQUEST: &str = "invalid_request";
    pub const PERMISSION_DENIED: &str = "permission_denied";
    pub const NOT_FOUND: &str = "not_found";
    pub const PLUGIN_ERROR: &str = "plugin_error";
    pub const PLUGIN_TIMEOUT: &str = "plugin_timeout";
    pub const HOST_ERROR: &str = "host_error";
    pub const INVALID_RESPONSE: &str = "invalid_response";
}

pub const HOST_CALL_HTTP_REQUEST: &str = host_methods::HTTP_REQUEST;
pub const HOST_CALL_STORAGE_GET: &str = host_methods::STORAGE_GET;
pub const HOST_CALL_STORAGE_SET: &str = host_methods::STORAGE_SET;
pub const HOST_CALL_STORAGE_REMOVE: &str = host_methods::STORAGE_REMOVE;
pub const HOST_CALL_CREDENTIALS_GET: &str = host_methods::CREDENTIALS_GET;
pub const HOST_CALL_CREDENTIALS_SET: &str = host_methods::CREDENTIALS_SET;
pub const HOST_CALL_CREDENTIALS_DELETE: &str = host_methods::CREDENTIALS_DELETE;
pub const HOST_CALL_EVENTS_SUBSCRIBE: &str = host_methods::EVENTS_SUBSCRIBE;
pub const HOST_CALL_LOG_WRITE: &str = host_methods::LOG_WRITE;
pub const HOST_CALL_STORAGE_SCHEMA_GET: &str = host_methods::STORAGE_SCHEMA_GET;
pub const HOST_CALL_STORAGE_SCHEMA_SET: &str = host_methods::STORAGE_SCHEMA_SET;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct RpcError {
    pub code: String,
    pub message: String,
}

impl RpcError {
    pub fn new(code: impl Into<String>, message: impl Into<String>) -> Self {
        Self {
            code: code.into(),
            message: message.into(),
        }
    }

    pub fn permission_denied(message: impl Into<String>) -> Self {
        Self::new(error_codes::PERMISSION_DENIED, message)
    }

    pub fn invalid_request(message: impl Into<String>) -> Self {
        Self::new(error_codes::INVALID_REQUEST, message)
    }
}

/// 双向 JSON 消息：主程序发 `rpc_request`，宿主回 `rpc_result`；
/// 插件调用宿主能力时宿主发 `host_call`，主程序回 `host_result`。
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(tag = "kind", rename_all = "snake_case")]
pub enum RpcMessage {
    RpcRequest {
        id: u64,
        method: String,
        #[serde(default)]
        params: Value,
    },
    RpcResult {
        id: u64,
        #[serde(default)]
        result: Value,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        error: Option<RpcError>,
    },
    HostCall {
        call_id: String,
        plugin_id: String,
        method: String,
        #[serde(default)]
        params: Value,
    },
    HostResult {
        call_id: String,
        #[serde(default)]
        result: Value,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        error: Option<RpcError>,
    },
    Event {
        method: String,
        #[serde(default)]
        params: Value,
    },
}

impl RpcMessage {
    pub fn request(id: u64, method: impl Into<String>, params: Value) -> Self {
        RpcMessage::RpcRequest {
            id,
            method: method.into(),
            params,
        }
    }

    pub fn result(id: u64, result: Value) -> Self {
        RpcMessage::RpcResult {
            id,
            result,
            error: None,
        }
    }

    pub fn error(id: u64, error: RpcError) -> Self {
        RpcMessage::RpcResult {
            id,
            result: Value::Null,
            error: Some(error),
        }
    }

    pub fn host_call(
        call_id: impl Into<String>,
        plugin_id: impl Into<String>,
        method: impl Into<String>,
        params: Value,
    ) -> Self {
        RpcMessage::HostCall {
            call_id: call_id.into(),
            plugin_id: plugin_id.into(),
            method: method.into(),
            params,
        }
    }

    pub fn host_result(call_id: impl Into<String>, result: Value) -> Self {
        RpcMessage::HostResult {
            call_id: call_id.into(),
            result,
            error: None,
        }
    }

    pub fn host_error(call_id: impl Into<String>, error: RpcError) -> Self {
        RpcMessage::HostResult {
            call_id: call_id.into(),
            result: Value::Null,
            error: Some(error),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn messages_round_trip() {
        let messages = vec![
            RpcMessage::request(1, plugin_methods::HOST_PING, json!({"hello":"world"})),
            RpcMessage::result(1, json!(true)),
            RpcMessage::error(2, RpcError::permission_denied("denied")),
            RpcMessage::host_call(
                "call-1",
                "com.example.radio",
                HOST_CALL_HTTP_REQUEST,
                json!({}),
            ),
            RpcMessage::host_result("call-1", json!({"status":200})),
            RpcMessage::host_error("call-2", RpcError::new(error_codes::HOST_ERROR, "boom")),
            RpcMessage::Event {
                method: "player.started".into(),
                params: json!({}),
            },
        ];
        for message in messages {
            let raw = serde_json::to_string(&message).unwrap();
            let parsed: RpcMessage = serde_json::from_str(&raw).unwrap();
            assert_eq!(parsed, message);
        }
    }

    #[test]
    fn kind_tags_are_stable() {
        let json = serde_json::to_value(RpcMessage::request(7, "host.ping", json!({}))).unwrap();
        assert_eq!(json["kind"], "rpc_request");
        assert_eq!(json["id"], 7);
        let json = serde_json::to_value(RpcMessage::host_call("c", "p", "http.request", json!({})))
            .unwrap();
        assert_eq!(json["kind"], "host_call");
        assert_eq!(json["method"], "http.request");
    }
}
