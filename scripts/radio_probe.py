#!/usr/bin/env python3
"""P3 电台流探测与健康度报告（仅标准库；只读网络，不改种子、不自动删除电台）。

探测阶段：DNS → TCP 连接 → TLS 握手（https）→ HTTP/ICY 响应与重定向 →
Content-Type / ICY 头 / 首包签名（MP3/AAC/OGG/OPUS/FLAC/WAV/MP4/HLS）。
默认抽样 30 条、并发 4、单条超时 6 秒，按来源分层抽样，输出到 out/radio-probe-report.json。
失败只记录在报告里，后续可按多次报告再决定标记/隐藏策略，不会直接删除目录记录。

用法：
  python scripts/radio_probe.py --sample 30 --concurrency 4 --timeout 6
  python scripts/radio_probe.py --sample 30 --out out/radio-probe-report.json
"""
from __future__ import annotations

import argparse
import collections
import concurrent.futures as futures
import datetime as dt
import json
import pathlib
import random
import socket
import ssl
import sys
import time
import urllib.parse

SCRIPT_DIR = pathlib.Path(__file__).resolve().parent
REPO = SCRIPT_DIR.parent
DEFAULT_SEED = REPO / "assets" / "radio" / "catalog_seed.json"
DEFAULT_OUT = REPO / "out" / "radio-probe-report.json"
UA = "MyTranscript-RadioProbe/1.0 (+https://github.com/lzoreal/MyTranscript-GPUI)"


def source_of(row: dict) -> str:
    sid = str(row.get("stationuuid") or "")
    if ":" not in sid:
        return "rb"
    return sid.split(":", 1)[0]


def declared_family(codec: str) -> str:
    c = (codec or "").strip().upper()
    if not c:
        return ""
    if c.startswith("AAC") or c in ("M4A", "MP4") or "H.264" in c or "MPEG-4" in c:
        return "AAC"
    if c in ("MP3", "MPEG", "MPEG-LAYER3"):
        return "MP3"
    if c in ("OGG", "VORBIS"):
        return "OGG"
    if c == "OPUS":
        return "OPUS"
    if c in ("HLS", "M3U8"):
        return "HLS"
    if c in ("FLAC", "WAV", "WAVE"):
        return c
    return c


def detect_media_signature(data: bytes) -> tuple[str, int]:
    """从首包识别容器/编码，返回 (family, offset)；未知返回 ("", -1)。"""
    if not data:
        return "", -1
    # 跳过 UTF-8 BOM / 前导空白后识别 HLS 文本清单。
    head_text = data[:512].lstrip(b"\xef\xbb\xbf \t\r\n")
    if head_text.startswith(b"#EXTM3U"):
        return "HLS", len(data) - len(head_text)
    # 跳过 ID3v2 头定位 MP3 帧。
    idx = 0
    if data.startswith(b"ID3") and len(data) >= 10:
        size = ((data[6] & 0x7F) << 21) | ((data[7] & 0x7F) << 14) | ((data[8] & 0x7F) << 7) | (data[9] & 0x7F)
        if 10 <= size <= len(data) + 1_000_000:
            idx = min(len(data) - 1, 10 + size)
    for i in range(idx, min(len(data) - 3, idx + 4096)):
        b0, b1 = data[i], data[i + 1]
        if b0 == 0xFF and (b1 & 0xE0) == 0xE0:
            # MPEG audio: layer bits (b1>>1)&3 != 0；ADTS AAC: layer bits == 0。
            layer = (b1 >> 1) & 0x03
            if layer == 0:
                return "AAC", i
            return "MP3", i
        if data[i:i + 4] == b"OggS":
            window = data[i:i + 256]
            return ("OPUS" if b"OpusHead" in window else "OGG"), i
        if data[i:i + 4] == b"fLaC":
            return "FLAC", i
        if data[i:i + 8] == b"RIFF" and data[i + 8:i + 12] == b"WAVE":
            return "WAV", i
        if data[i + 4:i + 8] == b"ftyp":
            return "AAC", i
    if b"<html" in data[:2048].lower() or b"<!doctype html" in data[:2048].lower():
        return "HTML", 0
    return "", -1


def codec_match(declared: str, detected: str, content_type: str = "") -> bool | None:
    fam = declared_family(declared)
    det = detected.upper()
    ctype = (content_type or "").lower()
    if not det:
        if "mpegurl" in ctype or "m3u8" in ctype:
            det = "HLS"
        elif "audio/aac" in ctype or "audio/aacp" in ctype:
            det = "AAC"
        elif "audio/mpeg" in ctype or "audio/mp3" in ctype:
            det = "MP3"
        elif "ogg" in ctype:
            det = "OGG"
        elif "flac" in ctype:
            det = "FLAC"
    if not fam or not det:
        return None
    if det == "OPUS":
        return fam in ("OPUS", "OGG")
    if fam == "OGG" and det == "OPUS":
        return True
    return fam == det


def sample_rows(rows: list[dict], sample: int, rng_seed: int) -> list[dict]:
    if sample <= 0:
        return []
    rng = random.Random(rng_seed)
    groups: dict[str, list[dict]] = collections.defaultdict(list)
    for row in sorted(rows, key=lambda r: str(r.get("stationuuid") or "")):
        if str(row.get("url_resolved") or "").strip():
            groups[source_of(row)].append(row)
    for values in groups.values():
        rng.shuffle(values)
    order = sorted(groups.keys())
    picked: list[dict] = []
    index = 0
    while len(picked) < sample:
        progressed = False
        for key in order:
            values = groups[key]
            if index < len(values):
                picked.append(values[index])
                progressed = True
                if len(picked) >= sample:
                    break
        if not progressed:
            break
        index += 1
    return picked


def parse_headers(raw: bytes) -> tuple[int, bool, dict[str, str]]:
    text = raw.decode("iso-8859-1", "replace")
    lines = text.split("\r\n")
    if len(lines) == 1:
        lines = text.split("\n")
    first = lines[0] if lines else ""
    icy = first.upper().startswith("ICY ")
    status = 0
    parts = first.split()
    if len(parts) >= 2 and parts[1].isdigit():
        status = int(parts[1])
    headers: dict[str, str] = {}
    for line in lines[1:]:
        if not line or line in ("\r", "\n"):
            continue
        if ":" in line:
            k, v = line.split(":", 1)
            headers[k.strip().lower()] = v.strip()
    return status, icy, headers


def probe_one(url: str, timeout: float = 6.0, max_bytes: int = 32768, max_redirects: int = 5) -> dict:
    started = time.monotonic()
    result: dict = {
        "url": url,
        "dns_ok": False,
        "tcp_ok": False,
        "tls_ok": None,
        "http_status": 0,
        "final_url": url,
        "redirects": [],
        "icy": False,
        "content_type": "",
        "server": "",
        "icy_name": "",
        "icy_br": "",
        "bytes_read": 0,
        "signature": "",
        "signature_offset": -1,
        "declared_codec": "",
        "codec_match": None,
        "ok": False,
        "error_stage": "",
        "error": "",
        "response_ms": 0,
        "elapsed_ms": 0,
    }
    current = url.strip()
    try:
        for hop in range(max_redirects + 1):
            p = urllib.parse.urlsplit(current)
            if p.scheme.lower() not in ("http", "https") or not p.hostname:
                result["error_stage"] = "url"
                result["error"] = f"invalid url {current!r}"
                return finalize(result, started)
            host = p.hostname
            port = p.port or (443 if p.scheme.lower() == "https" else 80)
            try:
                infos = socket.getaddrinfo(host, port, type=socket.SOCK_STREAM)
                result["dns_ok"] = True
            except OSError as exc:
                result["error_stage"] = "dns"
                result["error"] = str(exc)
                return finalize(result, started)
            sock = None
            try:
                sock = socket.create_connection(infos[0][4], timeout=timeout)
                result["tcp_ok"] = True
            except OSError as exc:
                result["error_stage"] = "connect"
                result["error"] = str(exc)
                return finalize(result, started)
            try:
                if p.scheme.lower() == "https":
                    try:
                        ctx = ssl.create_default_context()
                        sock = ctx.wrap_socket(sock, server_hostname=host)
                        result["tls_ok"] = True
                    except Exception as exc:  # noqa: BLE001
                        result["tls_ok"] = False
                        result["error_stage"] = "tls"
                        result["error"] = str(exc)
                        return finalize(result, started)
                path = p.path or "/"
                if p.query:
                    path += "?" + p.query
                req = (
                    f"GET {path} HTTP/1.1\r\n"
                    f"Host: {host}\r\n"
                    f"User-Agent: {UA}\r\n"
                    "Accept: */*\r\n"
                    "Icy-MetaData: 1\r\n"
                    "Connection: close\r\n\r\n"
                ).encode("ascii", "replace")
                try:
                    sock.settimeout(timeout)
                    sock.sendall(req)
                except OSError as exc:
                    result["error_stage"] = "request"
                    result["error"] = str(exc)
                    return finalize(result, started)
                deadline = time.monotonic() + timeout
                raw = bytearray()
                while len(raw) < 16384 and time.monotonic() < deadline:
                    try:
                        chunk = sock.recv(min(4096, 16384 - len(raw)))
                    except socket.timeout:
                        break
                    if not chunk:
                        break
                    raw.extend(chunk)
                    if b"\r\n\r\n" in raw or b"\n\n" in raw:
                        break
                if not raw:
                    result["error_stage"] = "timeout" if time.monotonic() >= deadline else "read"
                    result["error"] = "empty response"
                    return finalize(result, started)
                sep = b"\r\n\r\n" if b"\r\n\r\n" in raw else b"\n\n"
                if sep not in raw:
                    result["error_stage"] = "read"
                    result["error"] = "incomplete response headers"
                    return finalize(result, started)
                head, body = bytes(raw).split(sep, 1)
                result["response_ms"] = int((time.monotonic() - started) * 1000)
                status, icy, headers = parse_headers(head)
                result["icy"] = icy
                result["http_status"] = status
                result["server"] = headers.get("server", "")
                result["content_type"] = headers.get("content-type", "")
                result["icy_name"] = headers.get("icy-name", "")
                result["icy_br"] = headers.get("icy-br", "")
                loc = headers.get("location", "")
                if status in (301, 302, 303, 307, 308) and loc:
                    next_url = urllib.parse.urljoin(current, loc)
                    if next_url == current or len(result["redirects"]) >= max_redirects:
                        result["error_stage"] = "redirect"
                        result["error"] = "redirect loop"
                        return finalize(result, started)
                    result["redirects"].append({
                        "status": status, "location": loc, "next": next_url,
                    })
                    current = next_url
                    result["final_url"] = current
                    sock.close()
                    sock = None
                    continue
                if status not in (200, 0) and not icy:
                    result["error_stage"] = "status"
                    result["error"] = f"HTTP {status}"
                    return finalize(result, started)
                # 继续读少量首包，供编码签名识别；不下载完整流。
                if len(body) < max_bytes and time.monotonic() < deadline:
                    while len(body) < max_bytes and time.monotonic() < deadline:
                        try:
                            chunk = sock.recv(min(4096, max_bytes - len(body)))
                        except socket.timeout:
                            break
                        except OSError:
                            break
                        if not chunk:
                            break
                        body += chunk
                result["bytes_read"] = len(body)
                sig, off = detect_media_signature(body)
                result["signature"] = sig
                result["signature_offset"] = off
                ctype = result["content_type"].lower()
                playlist_ct = "mpegurl" in ctype or "m3u8" in ctype
                audio_ok = bool(sig) and sig != "HTML"
                ctype_audio = "audio/" in ctype and sig != "HTML"
                result["ok"] = (status in (200, 0) or icy) and (audio_ok or playlist_ct or ctype_audio)
                if not result["ok"]:
                    result["error_stage"] = "signature"
                    result["error"] = "unrecognized media signature"
                return finalize(result, started)
            finally:
                if sock is not None:
                    try:
                        sock.close()
                    except OSError:
                        pass
        result["error_stage"] = "redirect"
        result["error"] = "too many redirects"
        return finalize(result, started)
    except Exception as exc:  # noqa: BLE001
        result["error_stage"] = result["error_stage"] or "unknown"
        result["error"] = str(exc)
        return finalize(result, started)


def finalize(result: dict, started: float) -> dict:
    result["elapsed_ms"] = int((time.monotonic() - started) * 1000)
    return result


def probe_station(row: dict, timeout: float, max_bytes: int) -> dict:
    url = str(row.get("url_resolved") or "").strip()
    res = probe_one(url, timeout=timeout, max_bytes=max_bytes)
    res["stationuuid"] = str(row.get("stationuuid") or "")
    res["name"] = str(row.get("name") or "")
    res["source"] = source_of(row)
    res["declared_codec"] = str(row.get("codec") or "")
    res["codec_match"] = codec_match(res["declared_codec"], res["signature"], res["content_type"])
    return res


def main() -> int:
    ap = argparse.ArgumentParser(description="P3 电台流抽样探测")
    ap.add_argument("--seed", default=str(DEFAULT_SEED))
    ap.add_argument("--out", default=str(DEFAULT_OUT))
    ap.add_argument("--sample", type=int, default=30)
    ap.add_argument("--concurrency", type=int, default=4)
    ap.add_argument("--timeout", type=float, default=6.0)
    ap.add_argument("--max-bytes", type=int, default=32768)
    ap.add_argument("--rng-seed", type=int, default=20261231)
    args = ap.parse_args()

    seed_path = pathlib.Path(args.seed).resolve()
    rows = json.loads(seed_path.read_text(encoding="utf-8"))
    if not isinstance(rows, list):
        print("seed must be a JSON array", file=sys.stderr)
        return 1
    picked = sample_rows(rows, max(0, min(args.sample, 200)), args.rng_seed)
    started = time.monotonic()
    results: list[dict] = []
    workers = max(1, min(args.concurrency, 16))
    if picked:
        with futures.ThreadPoolExecutor(max_workers=workers) as pool:
            future_map = {
                pool.submit(probe_station, row, args.timeout, args.max_bytes): row
                for row in picked
            }
            for fut in futures.as_completed(future_map):
                results.append(fut.result())
    # 按原抽样顺序输出，便于复现。
    order = {str(row.get("stationuuid") or ""): i for i, row in enumerate(picked)}
    results.sort(key=lambda r: order.get(str(r.get("stationuuid") or ""), 10**9))
    ok_count = sum(1 for r in results if r["ok"])
    stages = collections.Counter(r["error_stage"] for r in results if r["error_stage"])
    signatures = collections.Counter(r["signature"] or "unknown" for r in results)
    matches = collections.Counter(
        "true" if r["codec_match"] is True else "false" if r["codec_match"] is False else "unknown"
        for r in results
    )
    doc = {
        "schema": 1,
        "generatedAt": dt.datetime.now(dt.timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z"),
        "seed": str(seed_path),
        "sampleRequested": args.sample,
        "sampleActual": len(picked),
        "concurrency": workers,
        "timeoutSec": args.timeout,
        "elapsedSec": round(time.monotonic() - started, 1),
        "summary": {
            "ok": ok_count,
            "failed": len(results) - ok_count,
            "okRate": round(ok_count * 100.0 / len(results), 2) if results else 0.0,
            "errorStages": dict(stages),
            "signatures": dict(signatures),
            "codecMatch": dict(matches),
        },
        "results": results,
    }
    out = pathlib.Path(args.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(doc, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps({k: v for k, v in doc.items() if k != "results"}, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
