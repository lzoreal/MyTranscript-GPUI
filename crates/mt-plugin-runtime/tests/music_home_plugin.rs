//! 在真实 QuickJS 运行时里加载内置 music-home 插件，验证扫码登录/凭据链路可用。

use std::collections::HashMap;
use std::sync::{Arc, Mutex};

use mt_plugin_protocol::RpcError;
use mt_plugin_runtime::{HostBridge, HostCallContext, PluginRuntime, RuntimeLimits};
use serde_json::{Value, json};

#[derive(Default)]
struct MusicHost {
    storage: Mutex<HashMap<String, Value>>,
    credentials: Mutex<HashMap<String, Value>>,
    polls: Mutex<u32>,
    http_calls: Mutex<Vec<Value>>,
}

impl HostBridge for MusicHost {
    fn call_host(
        &self,
        _context: &HostCallContext,
        method: &str,
        params: Value,
    ) -> Result<Value, RpcError> {
        match method {
            "storage.get" => {
                let key = params.get("key").and_then(Value::as_str).unwrap_or("");
                Ok(self
                    .storage
                    .lock()
                    .unwrap()
                    .get(key)
                    .cloned()
                    .unwrap_or(Value::Null))
            }
            "storage.set" => {
                let key = params
                    .get("key")
                    .and_then(Value::as_str)
                    .unwrap_or("")
                    .to_string();
                let value = params.get("value").cloned().unwrap_or(Value::Null);
                if value.is_null() {
                    self.storage.lock().unwrap().remove(&key);
                } else {
                    self.storage.lock().unwrap().insert(key, value);
                }
                Ok(json!(true))
            }
            "storage.remove" => {
                let key = params.get("key").and_then(Value::as_str).unwrap_or("");
                self.storage.lock().unwrap().remove(key);
                Ok(json!(true))
            }
            "credentials.get" => {
                let key = params.get("key").and_then(Value::as_str).unwrap_or("");
                Ok(self
                    .credentials
                    .lock()
                    .unwrap()
                    .get(key)
                    .cloned()
                    .unwrap_or(Value::Null))
            }
            "credentials.set" => {
                let key = params
                    .get("key")
                    .and_then(Value::as_str)
                    .unwrap_or("")
                    .to_string();
                let value = params.get("value").cloned().unwrap_or(Value::Null);
                self.credentials.lock().unwrap().insert(key, value);
                Ok(json!(true))
            }
            "credentials.delete" => {
                let key = params.get("key").and_then(Value::as_str).unwrap_or("");
                self.credentials.lock().unwrap().remove(key);
                Ok(json!(true))
            }
            "http.request" => {
                self.http_calls.lock().unwrap().push(params.clone());
                let url = params.get("url").and_then(Value::as_str).unwrap_or("");
                if url == "https://interface.music.163.com/eapi/login/qrcode/unikey" {
                    let body = params.get("body").and_then(Value::as_str).unwrap_or("");
                    assert!(body.starts_with("params="), "body: {body}");
                    let cookie = params
                        .get("headers")
                        .and_then(|h| h.get("Cookie"))
                        .and_then(Value::as_str)
                        .unwrap_or("");
                    assert!(cookie.contains("deviceId="), "cookie: {cookie}");
                    return Ok(json!({
                        "status": 200,
                        "headers": { "set-cookie": "NMTID=quickjs-test; Path=/" },
                        "body": "{\"code\":200,\"unikey\":\"QUICKJS-KEY\"}"
                    }));
                }
                if url == "https://interface.music.163.com/eapi/login/qrcode/client/login" {
                    let body = params.get("body").and_then(Value::as_str).unwrap_or("");
                    assert!(body.starts_with("params="), "body: {body}");
                    assert!(
                        !body.contains("encSecKey="),
                        "eapi must not send encSecKey: {body}"
                    );
                    let mut polls = self.polls.lock().unwrap();
                    *polls += 1;
                    if *polls == 1 {
                        return Ok(json!({
                            "status": 200,
                            "headers": {},
                            "body": "{\"code\":801,\"message\":\"等待扫码\"}"
                        }));
                    }
                    return Ok(json!({
                        "status": 200,
                        "headers": { "set-cookie": "MUSIC_U=quickjs-token; Path=/\n__csrf=quickjs-csrf; Path=/" },
                        "body": "{\"code\":803}"
                    }));
                }
                if url.contains("/weapi/w/nuser/account/get") {
                    let body = params.get("body").and_then(Value::as_str).unwrap_or("");
                    assert!(
                        body.contains("params=") && body.contains("encSecKey="),
                        "body: {body}"
                    );
                    let cookie = params
                        .get("headers")
                        .and_then(|h| h.get("Cookie"))
                        .and_then(Value::as_str)
                        .unwrap_or("");
                    assert!(cookie.contains("MUSIC_U=quickjs-token"), "cookie: {cookie}");
                    return Ok(json!({
                        "status": 200,
                        "headers": { "set-cookie": "NMTID=quickjs-verified; Path=/" },
                        "body": "{\"account\":{\"id\":777},\"profile\":{\"nickname\":\"QuickJS 用户\",\"avatarUrl\":\"https://example.test/a.jpg\"}}"
                    }));
                }
                if url.contains("/api/nuser/account/get") {
                    return Ok(json!({
                        "status": 200,
                        "headers": {},
                        "body": "{\"account\":{\"id\":777},\"profile\":{\"nickname\":\"QuickJS 用户\",\"avatarUrl\":\"https://example.test/a.jpg\"}}"
                    }));
                }
                Err(RpcError::new(
                    "host_error",
                    format!("unexpected HTTP request in test: {url}"),
                ))
            }
            _ => Err(RpcError::new(
                "permission_denied",
                format!("unexpected host call: {method}"),
            )),
        }
    }
}

#[test]
fn music_home_login_qr_poll_runs_in_quickjs() {
    let mut runtime = PluginRuntime::new(RuntimeLimits::default()).expect("runtime initializes");
    let host = Arc::new(MusicHost::default());
    let source = include_str!("../../../assets/plugin-samples/music-home/main.mjs");
    runtime
        .load_plugin("music-home", source, host.clone())
        .expect("music-home plugin loads in QuickJS");

    let qr = runtime
        .invoke("media.home.loginQr", json!({ "provider": "netease" }))
        .expect("loginQr succeeds");
    assert_eq!(qr["key"], "QUICKJS-KEY");
    assert!(
        qr["imageUrl"]
            .as_str()
            .unwrap_or("")
            .contains("api.qrserver.com")
    );

    let waiting = runtime
        .invoke(
            "media.home.loginPoll",
            json!({ "provider": "netease", "key": "QUICKJS-KEY" }),
        )
        .expect("first poll succeeds");
    assert_eq!(waiting["state"], "waiting");

    let success = runtime
        .invoke(
            "media.home.loginPoll",
            json!({ "provider": "netease", "key": "QUICKJS-KEY" }),
        )
        .expect("second poll succeeds");
    assert_eq!(success["state"], "success");
    // 803 先立即返回成功，资料由 accounts 单独补全，避免单次 poll 里串联两次网络请求。
    assert_eq!(success["account"]["nickname"], "网易云音乐用户");

    let accounts = runtime
        .invoke("media.home.accounts", json!({}))
        .expect("accounts hydrates profile");
    let netease = accounts["accounts"]
        .as_array()
        .and_then(|items| items.iter().find(|item| item["provider"] == "netease"))
        .expect("netease account entry");
    assert_eq!(netease["uid"], "777");
    assert_eq!(netease["nickname"], "QuickJS 用户");

    let stored = host.credentials.lock().unwrap();
    let auth = stored
        .get("auth.netease")
        .and_then(Value::as_str)
        .expect("netease auth stored");
    assert!(auth.contains("MUSIC_U=quickjs-token"), "auth: {auth}");
    assert!(auth.contains("NMTID=quickjs-verified"), "auth: {auth}");
    assert!(
        !auth.contains("deviceId="),
        "device login cookie must not be saved: {auth}"
    );
    let calls = host.http_calls.lock().unwrap();
    assert!(calls.iter().any(|call| {
        call.get("url")
            .and_then(Value::as_str)
            .is_some_and(|u| u == "https://interface.music.163.com/eapi/login/qrcode/client/login")
    }));
    let first_poll = calls
        .iter()
        .find(|call| {
            call.get("url").and_then(Value::as_str).is_some_and(|u| {
                u == "https://interface.music.163.com/eapi/login/qrcode/client/login"
            })
        })
        .expect("eapi poll request");
    let body = first_poll.get("body").and_then(Value::as_str).unwrap_or("");
    assert!(body.starts_with("params="), "body: {body}");
    assert!(!body.contains("encSecKey="), "body: {body}");
    assert!(
        body[7..].chars().all(|c| c.is_ascii_hexdigit() || c == '%'),
        "body: {body}"
    );
}
