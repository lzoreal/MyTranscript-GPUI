//! 宿主进程与主程序之间的长度前缀 JSON 帧编解码。
//!
//! 帧格式：4 字节大端无符号长度（不含帧头）+ UTF-8 JSON 正文。
//! 桌面端走 stdio，Android 端走本地 socket / Binder 时使用同一套帧。

use std::io::{self, Read, Write};

use crate::rpc::RpcMessage;

/// 单帧上限，防止异常长度导致内存分配攻击。P0 的搜索结果与组件树远小于此值。
pub const MAX_FRAME_BYTES: usize = 16 * 1024 * 1024;

/// 把一条 RPC 消息写成带长度前缀的帧并刷新。
pub fn write_frame<W: Write>(writer: &mut W, message: &RpcMessage) -> io::Result<()> {
    let payload = serde_json::to_vec(message)
        .map_err(|err| io::Error::new(io::ErrorKind::InvalidData, err.to_string()))?;
    if payload.len() > MAX_FRAME_BYTES {
        return Err(io::Error::new(
            io::ErrorKind::InvalidInput,
            format!("frame exceeds {} bytes", MAX_FRAME_BYTES),
        ));
    }
    let len = (payload.len() as u32).to_be_bytes();
    writer.write_all(&len)?;
    writer.write_all(&payload)?;
    writer.flush()
}

/// 读取一帧并解析为 RPC 消息。
///
/// 对端正常关闭（第一字节前即遇到 EOF）返回 `Ok(None)`；帧被截断或长度超限返回错误。
pub fn read_frame<R: Read>(reader: &mut R) -> io::Result<Option<RpcMessage>> {
    let mut len_buf = [0u8; 4];
    let mut filled = 0usize;
    while filled < len_buf.len() {
        match reader.read(&mut len_buf[filled..])? {
            0 if filled == 0 => return Ok(None),
            0 => {
                return Err(io::Error::new(
                    io::ErrorKind::UnexpectedEof,
                    "truncated frame header",
                ));
            }
            n => filled += n,
        }
    }
    let len = u32::from_be_bytes(len_buf) as usize;
    if len == 0 {
        return Err(io::Error::new(
            io::ErrorKind::InvalidData,
            "empty frame payload",
        ));
    }
    if len > MAX_FRAME_BYTES {
        return Err(io::Error::new(
            io::ErrorKind::InvalidData,
            format!("frame exceeds {} bytes", MAX_FRAME_BYTES),
        ));
    }
    let mut payload = vec![0u8; len];
    reader.read_exact(&mut payload)?;
    let message = serde_json::from_slice(&payload)
        .map_err(|err| io::Error::new(io::ErrorKind::InvalidData, err.to_string()))?;
    Ok(Some(message))
}

#[cfg(test)]
mod tests {
    use std::io::Cursor;

    use serde_json::json;

    use super::*;
    use crate::rpc::{RpcError, RpcMessage};

    #[test]
    fn roundtrips_request_result_and_host_call() {
        let messages = vec![
            RpcMessage::request(1, "plugin.load", json!({ "pluginId": "a.b" })),
            RpcMessage::result(1, json!({ "items": [] })),
            RpcMessage::error(2, RpcError::permission_denied("no")),
            RpcMessage::host_call(
                "c1",
                "a.b",
                "http.request",
                json!({ "url": "https://x.test" }),
            ),
            RpcMessage::host_result("c1", json!({ "status": 200 })),
        ];
        let mut buf = Vec::new();
        for message in &messages {
            write_frame(&mut buf, message).unwrap();
        }
        let mut cursor = Cursor::new(buf);
        for expected in messages {
            let actual = read_frame(&mut cursor).unwrap().unwrap();
            assert_eq!(actual, expected);
        }
        assert!(read_frame(&mut cursor).unwrap().is_none());
    }

    #[test]
    fn rejects_oversized_or_truncated_frames() {
        let mut oversized = Vec::new();
        oversized.extend_from_slice(&((MAX_FRAME_BYTES as u32) + 1).to_be_bytes());
        let err = read_frame(&mut Cursor::new(oversized)).unwrap_err();
        assert_eq!(err.kind(), io::ErrorKind::InvalidData);

        let truncated = vec![0u8, 0, 0, 8, b'{', b'}'];
        let err = read_frame(&mut Cursor::new(truncated)).unwrap_err();
        assert_eq!(err.kind(), io::ErrorKind::UnexpectedEof);
    }
}
