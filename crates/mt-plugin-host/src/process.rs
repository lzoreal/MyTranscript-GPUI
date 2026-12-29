//! 宿主进程使用的主程序调用回传实现。
//!
//! 宿主进程把 `host_call` 帧写给主程序，然后在该调用对应的 channel 上阻塞等待
//! 主程序返回的 `host_result`。等待发生在插件 worker 线程，不会阻塞 stdin 读取线程，
//! 因此主程序的响应总能被及时分发回来。

use std::collections::HashMap;
use std::sync::mpsc;
use std::sync::{Arc, Mutex};
use std::time::Duration;

use mt_plugin_protocol::rpc::error_codes;
use mt_plugin_protocol::{RpcError, RpcMessage};
use serde_json::Value;

use crate::session::HostCaller;

/// 宿主进程等待单次 `host_result` 的默认超时。
const HOST_CALL_TIMEOUT: Duration = Duration::from_secs(30);

/// 尚未收到主程序响应的 `host_call` 表。
#[derive(Default)]
pub struct PendingHostCalls {
    pending: Mutex<HashMap<String, mpsc::Sender<Result<Value, RpcError>>>>,
}

impl PendingHostCalls {
    /// 登记一次调用并返回等待响应的接收端。
    pub fn register(&self, call_id: String) -> mpsc::Receiver<Result<Value, RpcError>> {
        let (tx, rx) = mpsc::channel();
        if let Ok(mut pending) = self.pending.lock() {
            pending.insert(call_id, tx);
        }
        rx
    }

    /// 用主程序的 `host_result` 完成一次调用。返回是否找到了对应登记。
    pub fn complete(
        &self,
        call_id: &str,
        result: Result<Value, RpcError>,
    ) -> bool {
        let sender = self
            .pending
            .lock()
            .ok()
            .and_then(|mut pending| pending.remove(call_id));
        match sender {
            Some(sender) => sender.send(result).is_ok(),
            None => false,
        }
    }

    /// 清理超时调用的登记，避免迟到响应占用内存。
    pub fn cancel(&self, call_id: &str) {
        if let Ok(mut pending) = self.pending.lock() {
            pending.remove(call_id);
        }
    }

    /// 当前未完成调用数（测试与健康检查使用）。
    pub fn len(&self) -> usize {
        self.pending.lock().map(|map| map.len()).unwrap_or(0)
    }

    pub fn is_empty(&self) -> bool {
        self.len() == 0
    }
}

/// 通过输出通道向主程序发送 `host_call` 的实现。
pub struct ProcessHostCaller {
    pending: Arc<PendingHostCalls>,
    out_tx: mpsc::Sender<RpcMessage>,
    timeout: Duration,
}

impl ProcessHostCaller {
    pub fn new(pending: Arc<PendingHostCalls>, out_tx: mpsc::Sender<RpcMessage>) -> Self {
        Self {
            pending,
            out_tx,
            timeout: HOST_CALL_TIMEOUT,
        }
    }

    pub fn with_timeout(mut self, timeout: Duration) -> Self {
        self.timeout = timeout;
        self
    }
}

impl HostCaller for ProcessHostCaller {
    fn call(
        &self,
        call_id: String,
        plugin_id: String,
        method: String,
        params: Value,
    ) -> Result<Value, RpcError> {
        let rx = self.pending.register(call_id.clone());
        let frame = RpcMessage::host_call(call_id.clone(), plugin_id, method, params);
        if self.out_tx.send(frame).is_err() {
            self.pending.cancel(&call_id);
            return Err(RpcError::new(
                error_codes::HOST_ERROR,
                "plugin host output channel is closed",
            ));
        }
        match rx.recv_timeout(self.timeout) {
            Ok(result) => result,
            Err(_) => {
                self.pending.cancel(&call_id);
                Err(RpcError::new(
                    error_codes::HOST_ERROR,
                    format!(
                        "host call timed out after {} ms",
                        self.timeout.as_millis()
                    ),
                ))
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use serde_json::json;

    use super::*;

    #[test]
    fn pending_call_is_completed_by_host_result() {
        let pending = Arc::new(PendingHostCalls::default());
        let (out_tx, out_rx) = mpsc::channel();
        let caller = ProcessHostCaller::new(pending.clone(), out_tx);
        let worker_caller = Arc::new(caller);
        let pending_for_thread = pending.clone();
        let handle = std::thread::spawn(move || {
            worker_caller.call(
                "demo:1".to_string(),
                "demo".to_string(),
                "http.request".to_string(),
                json!({ "url": "https://example.test" }),
            )
        });

        match out_rx.recv_timeout(Duration::from_secs(2)).unwrap() {
            RpcMessage::HostCall {
                call_id,
                plugin_id,
                method,
                params,
            } => {
                assert_eq!(call_id, "demo:1");
                assert_eq!(plugin_id, "demo");
                assert_eq!(method, "http.request");
                assert_eq!(params["url"], "https://example.test");
                assert!(pending_for_thread.complete(&call_id, Ok(json!({ "status": 200 }))));
            }
            other => panic!("unexpected frame: {other:?}"),
        }

        let response = handle.join().unwrap().unwrap();
        assert_eq!(response["status"], 200);
        assert!(pending.is_empty());
    }

    #[test]
    fn host_error_is_returned_to_worker() {
        let pending = Arc::new(PendingHostCalls::default());
        let (out_tx, out_rx) = mpsc::channel();
        let caller = Arc::new(ProcessHostCaller::new(pending.clone(), out_tx));
        let worker_caller = caller.clone();
        let pending_for_thread = pending.clone();
        let handle = std::thread::spawn(move || {
            worker_caller.call(
                "demo:2".to_string(),
                "demo".to_string(),
                "storage.set".to_string(),
                json!({ "key": "k", "value": 1 }),
            )
        });

        match out_rx.recv().unwrap() {
            RpcMessage::HostCall { call_id, .. } => {
                assert!(pending_for_thread.complete(
                    &call_id,
                    Err(RpcError::permission_denied("storage not granted"))
                ));
            }
            other => panic!("unexpected frame: {other:?}"),
        }

        let err = handle.join().unwrap().unwrap_err();
        assert_eq!(err.code, error_codes::PERMISSION_DENIED);
    }

    #[test]
    fn timeout_cleans_pending_entry() {
        let pending = Arc::new(PendingHostCalls::default());
        let (out_tx, _out_rx) = mpsc::channel();
        let caller = ProcessHostCaller::new(pending.clone(), out_tx)
            .with_timeout(Duration::from_millis(20));
        let err = caller
            .call(
                "demo:3".to_string(),
                "demo".to_string(),
                "http.request".to_string(),
                json!({}),
            )
            .unwrap_err();
        assert_eq!(err.code, error_codes::HOST_ERROR);
        assert!(pending.is_empty());
    }

    #[test]
    fn complete_unknown_call_returns_false() {
        let pending = PendingHostCalls::default();
        assert!(!pending.complete("missing", Ok(Value::Null)));
    }
}