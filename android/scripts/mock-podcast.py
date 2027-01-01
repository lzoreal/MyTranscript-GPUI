"""Local mock podcast feed for Android offline transcript cache verification.

Serves a tiny RSS feed, a small audio file (no decoding needed for download),
and a remote transcript JSON. Run on the host and expose to the emulator with
`adb reverse tcp:18082 tcp:18082`.
"""
import json
import sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 18082
BASE = f"http://127.0.0.1:{PORT}"
AUDIO = (b"ID3\x04\x00\x00\x00\x00\x00\x00" + bytes([0xFF, 0xFB, 0x90, 0x64]) * 16000)
TRANSCRIPT = {
    "version": "1.0.0",
    "segments": [
        {"startTime": 1.0, "endTime": 3.5, "body": "Offline transcript first line."},
        {"startTime": 4.0, "endTime": 6.0, "body": "Second cached line."},
    ],
}
FEED = f"""<?xml version="1.0" encoding="UTF-8"?>
<rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd" xmlns:podcast="https://podcastindex.org/namespace/1.0">
  <channel>
    <title>离线文字稿测试</title>
    <link>{BASE}/</link>
    <description>本地回环 RSS，用于验证下载时同步缓存文字稿。</description>
    <language>zh-cn</language>
    <itunes:author>本地测试</itunes:author>
    <item>
      <title>缓存测试单集</title>
      <guid isPermaLink="false">cache-ep-1</guid>
      <pubDate>Mon, 21 Dec 2026 08:00:00 +0800</pubDate>
      <description>验证下载完成后自动缓存在线文字稿。</description>
      <enclosure url="{BASE}/audio.mp3" length="{len(AUDIO)}" type="audio/mpeg" />
      <itunes:duration>120</itunes:duration>
      <podcast:transcript url="{BASE}/transcript.json" type="application/json" language="en" />
    </item>
  </channel>
</rss>
""".encode("utf-8")


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):
        return

    def do_GET(self):
        path = self.path.split("?", 1)[0]
        if path == "/feed.xml":
            self._send(200, "application/rss+xml; charset=utf-8", FEED)
        elif path == "/transcript.json":
            self._send(200, "application/json; charset=utf-8", json.dumps(TRANSCRIPT).encode("utf-8"))
        elif path == "/audio.mp3":
            self._send(200, "audio/mpeg", AUDIO)
        else:
            self._send(404, "text/plain", b"not found")

    def do_HEAD(self):
        path = self.path.split("?", 1)[0]
        if path == "/audio.mp3":
            self.send_response(200)
            self.send_header("Content-Type", "audio/mpeg")
            self.send_header("Content-Length", str(len(AUDIO)))
            self.send_header("Accept-Ranges", "bytes")
            self.end_headers()
        else:
            self._send(404, "text/plain", b"not found")

    def _send(self, code, content_type, body):
        self.send_response(code)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Accept-Ranges", "bytes")
        self.send_header("Connection", "close")
        self.end_headers()
        self.wfile.write(body)


if __name__ == "__main__":
    ThreadingHTTPServer(("127.0.0.1", PORT), Handler).serve_forever()