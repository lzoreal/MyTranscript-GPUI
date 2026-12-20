#!/usr/bin/env python3
"""Local mock Gemini endpoint for Android UI acceptance tests.

Usage: python mock-gemini.py <port> <log.jsonl> [expected_key]
The Android debug build uses `自建镜像` with base `http://127.0.0.1:<port>/{url}` so
NetRoute rewrites `https://generativelanguage.googleapis.com/...` into a loopback path;
the debug-only network security config allows cleartext to 127.0.0.1 while release stays
cleartext-blocked. Only supports POST ...:generateContent.
"""
import json
import sys
import urllib.parse
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 18081
LOG = sys.argv[2] if len(sys.argv) > 2 else "gemini-mock.jsonl"
EXPECTED_KEY = sys.argv[3] if len(sys.argv) > 3 else "AIzaSyTestKey1234567890abcd"

ADS = {"ads": [{"startSec": 0, "endSec": 5, "kind": "promo", "reason": "AI 模拟：开场赞助口播"}]}
CHAPTERS = {
    "chapters": [
        {"title": "开场寒暄", "startSec": 0},
        {"title": "嘉宾趣谈", "startSec": 120},
        {"title": "幕后花絮", "startSec": 600},
    ]
}
ANSWER = "AI 模拟回答：相关内容出现在 [0:05]，嘉宾正在聊有趣的事。"
DEFINITION = {"meaning": "adj. 有趣的；本句指让人发笑的趣事"}


def classify(prompt: str) -> str:
    if "只回复 OK" in prompt:
        return "test"
    if "播客广告区间识别助手" in prompt:
        return "ads"
    if "播客章节编辑" in prompt:
        return "chapters"
    if "英语学习词典助手" in prompt:
        return "word"
    return "ask"


def answer_text(kind: str) -> str:
    if kind == "test":
        return "OK"
    if kind == "ads":
        return json.dumps(ADS, ensure_ascii=False)
    if kind == "chapters":
        return json.dumps(CHAPTERS, ensure_ascii=False)
    if kind == "word":
        return json.dumps(DEFINITION, ensure_ascii=False)
    return ANSWER


def log(entry: dict) -> None:
    with open(LOG, "a", encoding="utf-8") as fh:
        fh.write(json.dumps(entry, ensure_ascii=False) + "\n")


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):
        return

    def _send(self, code: int, obj: dict) -> None:
        body = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Connection", "close")
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        """非 Gemini 请求（如镜像后的 RSS / 章节 JSON）按路径里的原始 URL 透传，避免启用镜像把其它请求打断。"""
        decoded = urllib.parse.unquote(self.path)
        original = decoded.lstrip("/")
        if not original.startswith(("http://", "https://")):
            log({"method": "GET", "decodedPath": decoded, "model": "", "authOk": True, "kind": "unknown-get", "status": 404})
            self._send(404, {"error": {"code": 404, "message": "unsupported mock path"}})
            return
        try:
            req = urllib.request.Request(original, method="GET", headers={"User-Agent": "myt-mock-mirror/1.0"})
            with urllib.request.urlopen(req, timeout=20) as resp:
                body = resp.read()
                code = resp.status
                ctype = resp.headers.get("Content-Type", "application/octet-stream")
        except Exception as exc:
            log({"method": "GET", "decodedPath": decoded, "model": "", "authOk": True, "kind": "proxy-error", "status": 502})
            self._send(502, {"error": {"code": 502, "message": str(exc)}})
            return
        log({"method": "GET", "decodedPath": decoded, "model": "", "authOk": True, "kind": "proxy", "status": code})
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Connection", "close")
        self.end_headers()
        self.wfile.write(body)

    def do_POST(self):
        decoded = urllib.parse.unquote(self.path)
        length = int(self.headers.get("Content-Length") or "0")
        raw = self.rfile.read(length) if length > 0 else b""
        auth_ok = self.headers.get("x-goog-api-key") == EXPECTED_KEY
        model = ""
        if ":generateContent" in decoded:
            model = decoded.rsplit("/models/", 1)[-1].split(":", 1)[0]
        if not auth_ok:
            log({"method": "POST", "decodedPath": decoded, "model": model, "authOk": False, "kind": "", "status": 400})
            # Gemini 对无效 Key 实际返回 HTTP 400 + error.message（客户端可读中文包装）。
            self._send(
                400,
                {"error": {"code": 400, "message": "API key not valid. Please pass a valid API key.", "status": "INVALID_ARGUMENT"}},
            )
            return
        if ":generateContent" not in decoded or not model:
            log({"method": "POST", "decodedPath": decoded, "model": model, "authOk": True, "kind": "unknown", "status": 404})
            self._send(404, {"error": {"code": 404, "message": "unsupported mock path"}})
            return
        try:
            root = json.loads(raw.decode("utf-8"))
            prompt = root["contents"][0]["parts"][0]["text"]
            kind = classify(prompt)
        except Exception as exc:  # malformed request
            log({"method": "POST", "decodedPath": decoded, "model": model, "authOk": True, "kind": "bad-request", "status": 400})
            self._send(400, {"error": {"code": 400, "message": f"bad request: {exc}"}})
            return
        text = answer_text(kind)
        log({"method": "POST", "decodedPath": decoded, "model": model, "authOk": True, "kind": kind, "status": 200})
        self._send(
            200,
            {
                "candidates": [
                    {
                        "content": {"role": "model", "parts": [{"text": text}]},
                        "finishReason": "STOP",
                    }
                ]
            },
        )


if __name__ == "__main__":
    server = ThreadingHTTPServer(("127.0.0.1", PORT), Handler)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()