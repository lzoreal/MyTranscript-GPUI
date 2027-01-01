//! `mt-plugin-host` 可执行入口：stdio 长度前缀 JSON-RPC 宿主进程。
//!
//! 主程序通过 stdin 发送 `rpc_request` / `host_result`，通过 stdout 接收
//! `rpc_result` / `host_call`。stdout 只用于协议帧，日志只能走 stderr。

use std::io::{self, stdin, stdout};
use std::process::ExitCode;
use std::sync::Arc;
use std::sync::mpsc;
use std::thread;

use mt_plugin_host::{HostSession, PendingHostCalls, ProcessHostCaller};
use mt_plugin_protocol::{RpcMessage, read_frame, write_frame};

fn main() -> ExitCode {
    // state-ok: 独立插件宿主进程的主 RPC 输出通道，供写线程串行发送。
    let (out_tx, out_rx) = mpsc::channel::<RpcMessage>();
    let writer = thread::Builder::new()
        .name("mt-plugin-host-writer".to_string())
        .spawn(move || {
            let stdout = stdout();
            let mut out = stdout.lock();
            for message in out_rx {
                if let Err(err) = write_frame(&mut out, &message) {
                    eprintln!("mt-plugin-host: write failed: {err}");
                    break;
                }
            }
        });

    let pending = Arc::new(PendingHostCalls::default());
    let caller = Arc::new(ProcessHostCaller::new(pending.clone(), out_tx.clone()));
    let session = Arc::new(HostSession::new(caller));

    let stdin = stdin();
    let mut input = stdin.lock();
    loop {
        match read_frame(&mut input) {
            Ok(Some(message)) => match message {
                RpcMessage::RpcRequest { id, method, params } => {
                    let session = session.clone();
                    let out_tx = out_tx.clone();
                    if let Err(err) = thread::Builder::new()
                        .name(format!("mt-plugin-host-req-{id}"))
                        .spawn(move || {
                            let response = session.handle_request(id, &method, params);
                            let _ = out_tx.send(response);
                        })
                    {
                        eprintln!("mt-plugin-host: failed to spawn request worker: {err}");
                    }
                }
                RpcMessage::HostResult {
                    call_id,
                    result,
                    error,
                } => {
                    let outcome = match error {
                        Some(err) => Err(err),
                        None => Ok(result),
                    };
                    let _ = pending.complete(&call_id, outcome);
                }
                _ => {}
            },
            Ok(None) => break,
            Err(err) => {
                eprintln!("mt-plugin-host: read failed: {err}");
                break;
            }
        }
    }

    session.shutdown();
    // `HostSession` 内的 caller 仍持有 out_tx 克隆；不先释放它，writer 永远等不到通道关闭，
    // 父进程退出、stdin 关闭后宿主也会残留成孤儿进程。
    drop(session);
    drop(out_tx);
    let _ = writer.and_then(|handle| {
        handle
            .join()
            .map_err(|_| io::Error::other("writer panicked"))
    });
    ExitCode::SUCCESS
}
