//! 插件宿主子进程客户端与看门狗基础。
//!
//! 主程序通过子进程 stdin/stdout 的帧协议与插件宿主通信；reader 线程负责分发
//! `rpc_result` 和 `host_call`，`host_call` 由主程序实现的能力代理处理后回写
//! `host_result`，因此插件调用宿主能力不会与等待结果互相死锁。

use std::collections::HashMap;
use std::io::{BufReader, Read};
use std::path::Path;
use std::process::{Child, ChildStdin, Command, Stdio};
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::mpsc;
use std::sync::{Arc, Mutex};
use std::thread;
use std::time::Duration;

use mt_plugin_protocol::rpc::error_codes;
use mt_plugin_protocol::{RpcError, RpcMessage, read_frame, write_frame};
use serde_json::Value;

use crate::error::ManagerError;

const DEFAULT_REQUEST_TIMEOUT: Duration = Duration::from_secs(30);

/// 插件宿主传输抽象：进程内嵌入宿主（Android `:plugin_host` Service）与
/// 独立子进程宿主（桌面）实现同一接口，管理器无需感知差异。
pub trait HostTransport: Send + Sync {
    fn request(&self, method: &str, params: Value) -> Result<Value, RpcError>;
    fn request_with_timeout(
        &self,
        method: &str,
        params: Value,
        timeout: Duration,
    ) -> Result<Value, RpcError>;
    fn is_alive(&self) -> bool;
    fn shutdown(&self);
}

/// 进程内宿主工厂：由平台层注入（Android JNI 等），避免管理器直接依赖宿主实现。
pub trait EmbeddedHostFactory: Send + Sync {
    fn spawn(
        &self,
        handler: Arc<dyn HostCallHandler>,
    ) -> Result<Arc<dyn HostTransport>, ManagerError>;
}

/// 主程序能力代理提供给宿主客户端的回调。
pub trait HostCallHandler: Send + Sync {
    fn handle_host_call(
        &self,
        plugin_id: &str,
        method: &str,
        params: Value,
    ) -> Result<Value, RpcError>;
}

type PendingMap = Mutex<HashMap<u64, mpsc::Sender<Result<Value, RpcError>>>>;

/// 已启动的插件宿主进程客户端。
pub struct PluginHostClient {
    child: Mutex<Child>,
    stdin: Arc<Mutex<ChildStdin>>,
    pending: Arc<PendingMap>,
    alive: Arc<AtomicBool>,
    next_id: AtomicU64,
    request_timeout: Duration,
    pid: u32,
}

impl PluginHostClient {
    /// 启动宿主进程并开始读取其 stdout。
    pub fn spawn(
        program: &Path,
        handler: Arc<dyn HostCallHandler>,
    ) -> Result<Arc<Self>, ManagerError> {
        if !program.is_file() {
            return Err(ManagerError::HostUnavailable(format!(
                "找不到插件宿主程序：{}",
                program.display()
            )));
        }
        // 进程级加固：清空继承环境（不向插件宿主泄露主程序令牌、代理、签名公钥等变量），
        // 只保留运行库需要的系统变量；工作目录固定为宿主程序所在目录，不继承主程序 stderr。
        let mut command = Command::new(program);
        command
            .env_clear()
            .current_dir(program.parent().unwrap_or_else(|| Path::new(".")))
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .stderr(Stdio::null());
        for key in [
            "SYSTEMROOT",
            "WINDIR",
            "PATH",
            "TEMP",
            "TMP",
            "HOME",
            "LANG",
            "LC_ALL",
            "SystemRoot",
            "ComSpec",
        ] {
            if let Some(value) = std::env::var_os(key) {
                command.env(key, value);
            }
        }
        #[cfg(windows)]
        {
            use std::os::windows::process::CommandExt;
            const CREATE_NO_WINDOW: u32 = 0x0800_0000;
            command.creation_flags(CREATE_NO_WINDOW);
        }
        let mut child = command
            .spawn()
            .map_err(|err| ManagerError::HostUnavailable(format!("启动插件宿主失败：{err}")))?;
        let pid = child.id();
        let stdin = child
            .stdin
            .take()
            .ok_or_else(|| ManagerError::HostUnavailable("插件宿主 stdin 不可用".to_string()))?;
        let stdout = child
            .stdout
            .take()
            .ok_or_else(|| ManagerError::HostUnavailable("插件宿主 stdout 不可用".to_string()))?;

        let stdin = Arc::new(Mutex::new(stdin));
        let pending: Arc<PendingMap> = Arc::new(Mutex::new(HashMap::new()));
        let alive = Arc::new(AtomicBool::new(true));

        let reader_stdin = stdin.clone();
        let reader_pending = pending.clone();
        let reader_alive = alive.clone();
        thread::Builder::new()
            .name("mt-plugin-host-reader".to_string())
            .spawn(move || {
                read_loop(stdout, handler, reader_stdin, reader_pending, reader_alive);
            })
            .map_err(|err| ManagerError::HostUnavailable(format!("启动宿主读取线程失败：{err}")))?;

        Ok(Arc::new(Self {
            child: Mutex::new(child),
            stdin,
            pending,
            alive,
            next_id: AtomicU64::new(1),
            request_timeout: DEFAULT_REQUEST_TIMEOUT,
            pid,
        }))
    }

    pub fn pid(&self) -> u32 {
        self.pid
    }

    /// 宿主进程是否仍在运行；退出状态会被看门狗记录。
    pub fn is_alive(&self) -> bool {
        if !self.alive.load(Ordering::SeqCst) {
            return false;
        }
        match self.child.lock() {
            Ok(mut child) => match child.try_wait() {
                Ok(None) => true,
                _ => {
                    self.alive.store(false, Ordering::SeqCst);
                    false
                }
            },
            Err(_) => false,
        }
    }

    /// 发送一个 RPC 请求并等待结果。
    pub fn request(&self, method: &str, params: Value) -> Result<Value, RpcError> {
        self.request_with_timeout(method, params, self.request_timeout)
    }

    pub fn request_with_timeout(
        &self,
        method: &str,
        params: Value,
        timeout: Duration,
    ) -> Result<Value, RpcError> {
        if !self.is_alive() {
            return Err(RpcError::new(
                error_codes::HOST_ERROR,
                "plugin host process is not running",
            ));
        }
        let id = self.next_id.fetch_add(1, Ordering::Relaxed);
        // state-ok: 宿主 RPC 单次调用应答通道，按请求 id 登记并由读线程回填。
        let (tx, rx) = mpsc::channel();
        if let Ok(mut pending) = self.pending.lock() {
            pending.insert(id, tx);
        }
        let frame = RpcMessage::request(id, method, params);
        let write_result = match self.stdin.lock() {
            Ok(mut stdin) => write_frame(&mut *stdin, &frame),
            Err(_) => Err(std::io::Error::other("stdin lock poisoned")),
        };
        if let Err(err) = write_result {
            if let Ok(mut pending) = self.pending.lock() {
                pending.remove(&id);
            }
            self.alive.store(false, Ordering::SeqCst);
            return Err(RpcError::new(
                error_codes::HOST_ERROR,
                format!("写入插件宿主失败：{err}"),
            ));
        }
        match rx.recv_timeout(timeout) {
            Ok(result) => result,
            Err(_) => {
                if let Ok(mut pending) = self.pending.lock() {
                    pending.remove(&id);
                }
                Err(RpcError::new(
                    error_codes::PLUGIN_TIMEOUT,
                    format!("插件宿主请求 `{method}` 超时"),
                ))
            }
        }
    }

    /// 查看待完成请求数量（测试与健康检查使用）。
    pub fn pending_count(&self) -> usize {
        self.pending.lock().map(|map| map.len()).unwrap_or(0)
    }

    /// 请求宿主进程退出并等待其被回收；用于应用退出或重启。
    pub fn shutdown(&self) {
        self.alive.store(false, Ordering::SeqCst);
        if let Ok(mut child) = self.child.lock() {
            let _ = child.kill();
            let _ = child.wait();
        }
        if let Ok(mut pending) = self.pending.lock() {
            for (_, sender) in pending.drain() {
                let _ = sender.send(Err(RpcError::new(
                    error_codes::HOST_ERROR,
                    "plugin host was shut down",
                )));
            }
        }
    }
}

impl HostTransport for PluginHostClient {
    fn request(&self, method: &str, params: Value) -> Result<Value, RpcError> {
        PluginHostClient::request(self, method, params)
    }

    fn request_with_timeout(
        &self,
        method: &str,
        params: Value,
        timeout: Duration,
    ) -> Result<Value, RpcError> {
        PluginHostClient::request_with_timeout(self, method, params, timeout)
    }

    fn is_alive(&self) -> bool {
        PluginHostClient::is_alive(self)
    }

    fn shutdown(&self) {
        PluginHostClient::shutdown(self)
    }
}

impl Drop for PluginHostClient {
    fn drop(&mut self) {
        self.alive.store(false, Ordering::SeqCst);
        if let Ok(mut child) = self.child.lock() {
            let _ = child.kill();
            let _ = child.wait();
        }
    }
}

fn read_loop<R: Read>(
    stdout: R,
    handler: Arc<dyn HostCallHandler>,
    stdin: Arc<Mutex<ChildStdin>>,
    pending: Arc<PendingMap>,
    alive: Arc<AtomicBool>,
) {
    let mut reader = BufReader::new(stdout);
    loop {
        match read_frame(&mut reader) {
            Ok(Some(message)) => match message {
                RpcMessage::RpcResult { id, result, error } => {
                    let outcome = match error {
                        Some(error) => Err(error),
                        None => Ok(result),
                    };
                    let sender = pending.lock().ok().and_then(|mut map| map.remove(&id));
                    if let Some(sender) = sender {
                        let _ = sender.send(outcome);
                    }
                }
                RpcMessage::HostCall {
                    call_id,
                    plugin_id,
                    method,
                    params,
                } => {
                    let outcome = handler.handle_host_call(&plugin_id, &method, params);
                    let response = match outcome {
                        Ok(value) => RpcMessage::host_result(call_id, value),
                        Err(error) => RpcMessage::host_error(call_id, error),
                    };
                    let write_result = match stdin.lock() {
                        Ok(mut stdin) => write_frame(&mut *stdin, &response),
                        Err(_) => Err(std::io::Error::other("stdin lock poisoned")),
                    };
                    if write_result.is_err() {
                        break;
                    }
                }
                _ => {}
            },
            Ok(None) => break,
            Err(_) => break,
        }
    }
    alive.store(false, Ordering::SeqCst);
    if let Ok(mut map) = pending.lock() {
        for (_, sender) in map.drain() {
            let _ = sender.send(Err(RpcError::new(
                error_codes::HOST_ERROR,
                "plugin host process exited",
            )));
        }
    }
}
