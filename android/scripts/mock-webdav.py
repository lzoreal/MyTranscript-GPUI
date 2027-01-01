#!/usr/bin/env python3
"""Local mock WebDAV endpoint for Android UI acceptance tests.

Usage: python mock-webdav.py <port> <store.json>
Only implements GET/PUT for /dav/mytranscript-sync.json with Basic auth alice:secret123.
Release/debug app connects to it through `adb reverse tcp:<port> tcp:<port>`; only the debug
manifest allows cleartext to loopback addresses.
"""
import base64
import os
import sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 18080
STORE = sys.argv[2] if len(sys.argv) > 2 else "webdav-store.json"
LOG = STORE + ".log"
EXPECTED_AUTH = "Basic " + base64.b64encode(b"alice:secret123").decode("ascii")
TARGET = "/dav/mytranscript-sync.json"


def log(line: str) -> None:
    with open(LOG, "a", encoding="utf-8") as fh:
        fh.write(line + "\n")


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):  # keep stdout quiet; request log goes to LOG
        return

    def _send(self, code: int, body: bytes = b"", content_type: str = "application/json") -> None:
        self.send_response(code)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Connection", "close")
        if code == 401:
            self.send_header("WWW-Authenticate", 'Basic realm="mock-webdav"')
        self.end_headers()
        if body:
            self.wfile.write(body)

    def _authorized(self) -> bool:
        if self.headers.get("Authorization") != EXPECTED_AUTH:
            self._send(401, b'{"error":"unauthorized"}')
            log(f"{self.command} {self.path} 401")
            return False
        return True

    def do_GET(self):
        if not self._authorized():
            return
        if self.path != TARGET:
            self._send(404, b'{"error":"not found"}')
            log(f"GET {self.path} 404")
            return
        if os.path.isfile(STORE):
            with open(STORE, "rb") as fh:
                body = fh.read()
            self._send(200, body)
            log(f"GET {self.path} 200 {len(body)}")
        else:
            self._send(404, b'{"error":"missing"}')
            log(f"GET {self.path} 404")

    def do_PUT(self):
        if not self._authorized():
            return
        if self.path != TARGET:
            self._send(404, b'{"error":"not found"}')
            log(f"PUT {self.path} 404")
            return
        length = int(self.headers.get("Content-Length") or "0")
        body = self.rfile.read(length)
        tmp = STORE + ".tmp"
        with open(tmp, "wb") as fh:
            fh.write(body)
        os.replace(tmp, STORE)
        self._send(201, b"")
        log(f"PUT {self.path} 201 {len(body)}")


if __name__ == "__main__":
    server = ThreadingHTTPServer(("127.0.0.1", PORT), Handler)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()