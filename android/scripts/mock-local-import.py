#!/usr/bin/env python3
"""本地回环 mock 服务：给「从链接导入」验收提供音频直链与 HTML 分享页。"""
import io
import math
import struct
import sys
import wave
from http.server import BaseHTTPRequestHandler, HTTPServer

import os
HOST = os.environ.get("MOCK_HOST", "0.0.0.0")
PORT = 18083


def make_wav(seconds: float = 1.2, rate: int = 16000) -> bytes:
    frames = int(seconds * rate)
    buf = io.BytesIO()
    with wave.open(buf, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(rate)
        samples = [int(6000 * math.sin(2 * math.pi * 440 * i / rate)) for i in range(frames)]
        w.writeframes(struct.pack("<" + "h" * len(samples), *samples))
    return buf.getvalue()


WAV = make_wav()


class Handler(BaseHTTPRequestHandler):
    def log_message(self, fmt, *args):
        sys.stderr.write("[mock-import] " + (fmt % args) + "\n")

    def do_GET(self):
        path = self.path.split("?", 1)[0]
        if path == "/test.wav":
            self.send_response(200)
            self.send_header("Content-Type", "audio/wav")
            self.send_header("Content-Length", str(len(WAV)))
            self.end_headers()
            self.wfile.write(WAV)
        elif path == "/redirect.wav":
            self.send_response(302)
            self.send_header("Location", "/test.wav")
            self.end_headers()
        elif path == "/page":
            body = b"<!doctype html><html><body><h1>Share page</h1></body></html>"
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
        else:
            self.send_response(404)
            self.end_headers()


if __name__ == "__main__":
    HTTPServer((HOST, PORT), Handler).serve_forever()