#!/usr/bin/env python3
"""在线补全 MyTranscript 内置电台目录字段，并生成可托管到 GitHub Pages 的增量更新包。

仅使用 Python 标准库，便于 GitHub Actions 直接运行：
- COOL Radio 公开目录：补齐 city / favicon / alt_urls / epg_config / now_playing_config / meta_type / lyrics_offset_ms / hq；
- Radio Browser 全量分页：按 stationuuid 与直播流 URL 匹配，补齐 favicon / homepage / country / city / codec / bitrate；
- 从缺失台标的电台官网解析 favicon（只接受可访问的 HTTPS 图片地址）；
- 根据直播流 URL 推断 codec / bitrate；
- 输出稀疏增量 JSON，App 通过 stationuuid 合并到内置种子。

输出格式（schema=1）：
{
  "schema": 1,
  "generatedAt": "2026-...Z",
  "total": 38135,
  "enriched": 12345,
  "stations": [
    {"stationuuid": "...", "favicon": "https://...", "city": "...", ...}
  ]
}
"""
from __future__ import annotations

import argparse
import concurrent.futures as futures
import datetime as dt
import html.parser
import json
import os
import pathlib
import queue
import random
import re
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request

REPO = pathlib.Path(__file__).resolve().parent.parent
if str(pathlib.Path(__file__).resolve().parent) not in sys.path:
    sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from radio_quality import (  # noqa: E402
    clean_url,
    country_code_for,
    homepage_suspect_reason,
    normalize_bitrate,
    normalize_codec,
    normalize_language,
)

SEED = REPO / "assets" / "radio" / "catalog_seed.json"
DEFAULT_OUT = REPO / "out" / "radio-catalog-update.json"
DEFAULT_REPORT = REPO / "out" / "radio-enrichment-report.json"

COOL_URL = "https://cooltv.top/radio_public.json"
RB_BASE = "https://de1.api.radio-browser.info/json/stations/search"
RB_HOSTS = (
    "https://de1.api.radio-browser.info",
    "https://de2.api.radio-browser.info",
)
RB_PAGE = 1000
RB_PAGES = 80
RB_WORKERS = 12

UA = "MyTranscript-RadioEnricher/1.0 (+https://github.com/lzoreal/MyTranscript-GPUI)"
BROWSER_UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"

DELTA_FIELDS = (
    "favicon", "homepage", "country", "country_code", "language", "city", "codec", "bitrate",
    "alt_urls", "epg_config", "now_playing_config", "meta_type",
    "lyrics_offset_ms", "hq",
)


def norm_url(raw: str) -> str:
    u = (raw or "").strip().lower()
    if not u:
        return ""
    u = u.replace("http://", "https://", 1) if u.startswith("http://") else u
    return u.rstrip("/")


def is_http_url(raw: str) -> bool:
    try:
        p = urllib.parse.urlparse((raw or "").strip())
        return p.scheme in ("http", "https") and bool(p.netloc)
    except Exception:
        return False


def is_https_url(raw: str) -> bool:
    return (raw or "").strip().lower().startswith("https://") and is_http_url(raw)


def read_url(url: str, timeout: float = 15.0, headers: dict | None = None, limit: int = 8 * 1024 * 1024) -> bytes:
    req = urllib.request.Request(url, headers={
        "User-Agent": UA,
        "Accept": "*/*",
        **(headers or {}),
    })
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        if resp.status != 200:
            raise urllib.error.HTTPError(url, resp.status, "HTTP error", resp.headers, None)
        return resp.read(limit)


def read_text(url: str, timeout: float = 15.0, headers: dict | None = None, limit: int = 8 * 1024 * 1024) -> str:
    return read_url(url, timeout=timeout, headers=headers, limit=limit).decode("utf-8", "replace")


def load_cool(seed_by_sid: dict) -> tuple[dict, int]:
    raw = read_text(COOL_URL, timeout=30, headers={
        "Referer": "https://cooltv.top/",
        "Origin": "https://cooltv.top",
        "User-Agent": BROWSER_UA,
        "Accept": "application/json,*/*;q=0.8",
    }, limit=16 * 1024 * 1024)
    doc = json.loads(raw)
    rows = doc.get("data") or []
    by_sid = {}
    by_url = {}
    name_seen = {}
    for row in rows:
        sid = (row.get("sid") or "").strip()
        if sid:
            by_sid[sid] = row
        for part in (row.get("stream_url") or "").split(";"):
            u = norm_url(part)
            if u:
                by_url.setdefault(u, row)
        name_key = (row.get("name") or "").strip().lower()
        if name_key:
            if name_key in name_seen:
                name_seen[name_key] = None
            else:
                name_seen[name_key] = row
    # 仅保留 COOL 目录内名称唯一的电台，避免同名台串台。
    by_name = {k: v for k, v in name_seen.items() if v is not None}
    return {"by_sid": by_sid, "by_url": by_url, "by_name": by_name}, len(rows)


def compact_json_obj(value) -> str:
    if value in (None, "", {}):
        return ""
    if isinstance(value, str):
        return value.strip()
    return json.dumps(value, ensure_ascii=False, separators=(",", ":"))


def apply_cool(stations: list[dict], cool: dict, cool_by_sid: dict) -> int:
    changed = 0
    by_sid = cool["by_sid"]
    by_url = cool["by_url"]
    by_name = cool.get("by_name", {})
    for s in stations:
        row = None
        uid = str(s.get("stationuuid", ""))
        if uid.startswith("cooltv:"):
            suffix = uid[len("cooltv:"):]
            # 种子 id 形如 cooltv:<sid>_<hash>；先从右剥离 hash，再按 sid 查。
            stem = suffix.rsplit("_", 1)[0] if "_" in suffix else suffix
            row = by_sid.get(stem) or by_sid.get(stem.lower())
            if row is None:
                key = norm_url(s.get("url_resolved", ""))
                if key:
                    row = by_url.get(key)
            if row is None and cool_by_sid.get(stem) is not None:
                row = cool_by_sid[stem]
        else:
            # 非 COOL 种子先按播放地址匹配，再退回唯一台名匹配，补齐 EPG/在播配置/城市/台标。
            key = norm_url(s.get("url_resolved", ""))
            if key:
                row = by_url.get(key)
            if row is None:
                row = by_name.get((s.get("name") or "").strip().lower())
        if row is None:
            continue
        before = dict(s)
        if not s.get("city") and (row.get("location") or row.get("city")):
            s["city"] = str(row.get("location") or row.get("city")).strip()
        logo = str(row.get("logo") or "").strip()
        if not s.get("favicon") and is_https_url(logo):
            s["favicon"] = logo
        if not s.get("country") and str(row.get("country") or "").strip():
            s["country"] = str(row["country"]).strip()
        # 最新 COOL 配置只在原来为空时补齐，不覆盖已有手工/历史适配。
        if not s.get("epg_config") and compact_json_obj(row.get("epg_api")):
            s["epg_config"] = compact_json_obj(row.get("epg_api"))
        if not s.get("now_playing_config") and compact_json_obj(row.get("now_playing")):
            s["now_playing_config"] = compact_json_obj(row.get("now_playing"))
        if not s.get("meta_type") and str(row.get("meta_type") or "").strip():
            s["meta_type"] = str(row["meta_type"]).strip()
        if not s.get("lyrics_offset_ms") and int(row.get("lyrics_offset_ms") or 0) > 0:
            s["lyrics_offset_ms"] = int(row.get("lyrics_offset_ms"))
        if not s.get("hq") and bool(row.get("hq")):
            s["hq"] = True
        if not s.get("alt_urls") and row.get("stream_url"):
            streams = []
            for part in str(row["stream_url"]).split(";"):
                u = part.strip()
                if is_http_url(u) and u != s.get("url_resolved") and u not in streams:
                    streams.append(u)
            if streams:
                s["alt_urls"] = streams[:6]
        if s != before:
            changed += 1
    return changed


def fetch_rb_page(offset: int) -> list[dict]:
    last = None
    for attempt in range(3):
        host = RB_HOSTS[attempt % len(RB_HOSTS)]
        url = f"{host}/json/stations/search?hidebroken=true&limit={RB_PAGE}&offset={offset}&order=stationuuid"
        try:
            raw = read_url(url, timeout=35, headers={"Accept": "application/json"}, limit=16 * 1024 * 1024)
            return json.loads(raw)
        except Exception as exc:  # noqa: BLE001
            last = exc
            time.sleep(1.2 + attempt * 1.5 + random.random())
    print(f"[rb] offset {offset} failed: {last}", file=sys.stderr)
    return []


def fetch_radio_browser(stations: list[dict]) -> dict:
    """分页抓取 Radio Browser，并只保留与种子 uuid / 直播流 URL 命中的记录。"""
    wanted_uuids = {s["stationuuid"] for s in stations if ":" not in s.get("stationuuid", "")}
    wanted_urls = {norm_url(s.get("url_resolved", "")) for s in stations if norm_url(s.get("url_resolved", ""))}
    keep_keys = ("stationuuid", "url_resolved", "url", "homepage", "favicon", "country",
                 "city", "codec", "bitrate", "tags", "language", "languagecodes")
    by_uuid = {}
    by_url = {}
    pages_ok = 0
    # 修复旧实现把 0..79 当作 offset 导致重复抓同一段的 bug；每页偏移量为 page_index * RB_PAGE。
    pages = [i * RB_PAGE for i in range(RB_PAGES)]
    with futures.ThreadPoolExecutor(max_workers=RB_WORKERS) as pool:
        for rows in pool.map(fetch_rb_page, pages):
            if not rows:
                continue
            pages_ok += 1
            if pages_ok % 20 == 0:
                print(f"[rb] pages ok={pages_ok}/{RB_PAGES}", flush=True)
            for row in rows:
                uid = (row.get("stationuuid") or "").strip()
                u1 = norm_url(row.get("url_resolved") or "")
                u2 = norm_url(row.get("url") or "")
                if uid not in wanted_uuids and u1 not in wanted_urls and u2 not in wanted_urls:
                    continue
                rec = {k: row.get(k) for k in keep_keys}
                if uid:
                    by_uuid.setdefault(uid, rec)
                if u1:
                    by_url.setdefault(u1, rec)
                if u2:
                    by_url.setdefault(u2, rec)
    print(f"[rb] pages ok={pages_ok}, matched uuid={len(by_uuid)}, url={len(by_url)}")
    return {"by_uuid": by_uuid, "by_url": by_url, "pages_ok": pages_ok}


def apply_rb(stations: list[dict], rb: dict) -> int:
    changed = 0
    by_uuid = rb["by_uuid"]
    by_url = rb["by_url"]
    for s in stations:
        uid = s.get("stationuuid", "")
        rec = by_uuid.get(uid) if ":" not in uid else None
        if rec is None:
            for u in (norm_url(s.get("url_resolved", "")),):
                if u and u in by_url:
                    rec = by_url[u]
                    break
        if rec is None:
            continue
        before = dict(s)
        if not s.get("favicon") and is_https_url(rec.get("favicon")):
            s["favicon"] = rec["favicon"].strip()
        candidate_home = (rec.get("homepage") or "").strip()
        # P1 清洗过的 homepage（含 homepage_raw）不回填，避免把台标/图片地址重新写回官网。
        if (not s.get("homepage") and not s.get("homepage_raw") and is_http_url(candidate_home)
                and not homepage_suspect_reason(candidate_home, rec.get("favicon") or s.get("favicon") or "")):
            s["homepage"] = candidate_home
        if not s.get("country") and str(rec.get("country") or "").strip():
            s["country"] = str(rec["country"]).strip()
        if not s.get("city") and str(rec.get("city") or "").strip():
            s["city"] = str(rec.get("city")).strip()
        if not s.get("codec") and str(rec.get("codec") or "").strip():
            s["codec"] = str(rec["codec"]).strip().upper()
        if not s.get("bitrate") and isinstance(rec.get("bitrate"), (int, float)) and int(rec["bitrate"]) > 0:
            s["bitrate"] = int(rec["bitrate"])
        if not s.get("language"):
            lang = normalize_language(rec.get("language") or rec.get("languagecodes"))
            if lang:
                s["language"] = lang
        if s != before:
            changed += 1
    return changed


CODEC_PATTERNS = (
    (re.compile(r"\.m3u8(?:[?#]|$)", re.I), "HLS"),
    (re.compile(r"\.mp3(?:[?#]|$)", re.I), "MP3"),
    (re.compile(r"\.aac(?:[?#]|$)", re.I), "AAC"),
    (re.compile(r"\.ogg(?:[?#]|$)", re.I), "OGG"),
    (re.compile(r"\.opus(?:[?#]|$)", re.I), "OPUS"),
    (re.compile(r"\.flac(?:[?#]|$)", re.I), "FLAC"),
    (re.compile(r"\.m4a(?:[?#]|$)", re.I), "AAC"),
)
BITRATE_RE = re.compile(r"(?:^|[^0-9])(\d{2,3})k(?:bps)?(?:[^0-9]|$)", re.I)


def infer_stream_fields(stations: list[dict]) -> int:
    changed = 0
    for s in stations:
        before = dict(s)
        url = str(s.get("url_resolved") or "")
        if not s.get("codec"):
            for pat, codec in CODEC_PATTERNS:
                if pat.search(url):
                    s["codec"] = codec
                    break
        if not s.get("bitrate"):
            m = BITRATE_RE.search(url)
            if m:
                n = int(m.group(1))
                if 16 <= n <= 640:
                    s["bitrate"] = n
        if s != before:
            changed += 1
    return changed


class IconLinkParser(html.parser.HTMLParser):
    def __init__(self):
        super().__init__()
        self.links: list[str] = []
        self.base: str | None = None

    def handle_starttag(self, tag, attrs):
        attrs = {k.lower(): (v or "") for k, v in attrs}
        if tag.lower() == "base" and attrs.get("href"):
            self.base = attrs["href"].strip()
        if tag.lower() != "link":
            return
        rel = attrs.get("rel", "").lower()
        if "icon" not in rel:
            return
        href = attrs.get("href", "").strip()
        if href and not href.startswith("data:"):
            self.links.append(href)


def validate_icon(url: str, timeout: float = 2.0) -> str | None:
    """确认地址可访问且内容像图片，最终跳转地址必须是 HTTPS。"""
    if not is_https_url(url):
        return None
    try:
        req = urllib.request.Request(url, headers={
            "User-Agent": BROWSER_UA,
            "Accept": "image/*,*/*;q=0.8",
            "Range": "bytes=0-16383",
        })
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            if resp.status not in (200, 206):
                return None
            final = resp.geturl()
            if not is_https_url(final):
                return None
            ctype = (resp.headers.get("Content-Type") or "").lower()
            data = resp.read(24576)
            if not data:
                return None
            if ctype.startswith("image/") or "svg" in ctype:
                return url
            if data.startswith((b"\x00\x00\x01\x00", b"\x89PNG\r\n\x1a\n", b"GIF8", b"\xff\xd8")) or data[:4] == b"RIFF":
                return url
            if b"<svg" in data[:1024].lower():
                return url
    except Exception:  # noqa: BLE001
        return None
    return None


STREAMISH_HOME = re.compile(
    r"(fastcast|listen2myradio|shoutcast|zeno\.fm|streamer|icecast|/stream|/proxy/|/listen|"
    r"\.m3u8(?:$|\?)|\.mp3(?:$|\?)|\.aac(?:$|\?)|(?::\d{2,5})(?:/|$))",
    re.I,
)


def homepage_candidates(stations: list[dict]) -> list[dict]:
    out = []
    for s in stations:
        if s.get("favicon"):
            continue
        home = (s.get("homepage") or "").strip()
        if not is_http_url(home) or STREAMISH_HOME.search(home):
            continue
        out.append(s)
    # 中文台优先，其余按原顺序；这样全量抓取时先拿到最常用的台标。
    cn_countries = {"China", "中国", "Hong Kong", "香港", "Taiwan", "中國台灣", "Singapore", "Malaysia"}
    out.sort(key=lambda s: 0 if s.get("country") in cn_countries else 1)
    return out


def discover_icon_for_station(station: dict) -> tuple[str, str] | None:
    home = (station.get("homepage") or "").strip()
    if not is_http_url(home):
        return None
    uid = station.get("stationuuid", "")
    parsed = urllib.parse.urlparse(home)
    https_origin = "https://" + parsed.netloc
    candidates: list[str] = []
    # 先快速探测官网根目录 /favicon.ico（绝大多数站点直接命中），避免抓整页 HTML。
    root_ico = urllib.parse.urljoin(https_origin, "/favicon.ico")
    ok = validate_icon(root_ico, timeout=1.8)
    if ok:
        return uid, ok
    page_html = ""
    page_base = home
    # 根目录图标不存在时再尝试解析官网首页 HTML；超过 1.6 秒的站点直接放弃。
    for page_url in ([home] if home.lower().startswith("https://") else ["https://" + home[len("http://"):], home]):
        try:
            page_html = read_url(page_url, timeout=2.2, headers={"User-Agent": BROWSER_UA, "Accept": "text/html,*/*;q=0.8"}, limit=196608).decode("utf-8", "replace")
            if page_html:
                page_base = page_url
                break
        except Exception:  # noqa: BLE001
            continue
    if page_html:
        parser = IconLinkParser()
        try:
            parser.feed(page_html)
        except Exception:  # noqa: BLE001
            pass
        base = urllib.parse.urljoin(page_base, parser.base or "")
        links = parser.links
        links.sort(key=lambda h: (0 if "apple" not in h.lower() else 1, 0 if "shortcut" not in h.lower() else 1))
        for href in links[:3]:
            absolute = urllib.parse.urljoin(base, href)
            if absolute.lower().startswith("http://"):
                absolute = "https://" + absolute[len("http://"):]
            if absolute not in candidates and absolute != root_ico:
                candidates.append(absolute)
    seen = set()
    for cand in candidates:
        if not cand or cand in seen:
            continue
        seen.add(cand)
        ok = validate_icon(cand)
        if ok:
            return uid, ok
    return None


def fill_favicons_from_sites(
    stations: list[dict],
    workers: int = 192,
    limit: int = 0,
    cache_path: str | None = None,
    max_seconds: float = 0,
) -> int:
    todo_all = homepage_candidates(stations)
    cache: dict[str, str] = {}
    if cache_path:
        try:
            cpath = pathlib.Path(cache_path)
            if cpath.is_file():
                cache = json.loads(cpath.read_text(encoding="utf-8"))
                if not isinstance(cache, dict):
                    cache = {}
        except Exception:  # noqa: BLE001
            cache = {}
    # 已探测过的台（包括未找到图标的空结果）直接跳过，支持中断后续跑。
    todo = [s for s in todo_all if s.get("stationuuid", "") not in cache]
    if limit > 0:
        todo = todo[:limit]
    print(f"[icons] candidates={len(todo_all)} cached={len(cache)} pending={len(todo)}", flush=True)
    started = time.time()
    deadline = started + max_seconds if max_seconds else 0
    total = len(todo)

    def save_cache() -> None:
        if not cache_path:
            return
        cpath = pathlib.Path(cache_path)
        cpath.parent.mkdir(parents=True, exist_ok=True)
        cpath.write_text(json.dumps(cache, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")

    if total:
        work: queue.Queue = queue.Queue()
        for s in todo:
            work.put(s)
        results: queue.Queue = queue.Queue()

        def worker() -> None:
            # 使用 daemon 线程：极少数域名 DNS 卡死时不阻塞主流程收尾，结果按缓存续跑。
            while True:
                try:
                    s = work.get_nowait()
                except queue.Empty:
                    return
                uid = s.get("stationuuid", "")
                icon = ""
                try:
                    res = discover_icon_for_station(s)
                    if res:
                        icon = res[1] or ""
                except Exception:  # noqa: BLE001
                    icon = ""
                results.put((uid, icon))

        for _ in range(min(max(1, workers), total)):
            threading.Thread(target=worker, daemon=True).start()
        done = 0
        last_save = time.time()
        while done < total:
            if deadline and time.time() >= deadline:
                print(f"[icons] time slice reached: {done}/{total}", flush=True)
                break
            try:
                uid, icon = results.get(timeout=0.3)
            except queue.Empty:
                if time.time() - last_save > 2:
                    save_cache()
                    last_save = time.time()
                continue
            cache[uid] = icon
            done += 1
            if done % 200 == 0 or time.time() - last_save > 2:
                save_cache()
                last_save = time.time()
                print(f"[icons] {done}/{total} cached={len(cache)}", flush=True)
        save_cache()
    changed = 0
    for s in todo_all:
        uid = s.get("stationuuid", "")
        icon = cache.get(uid) or ""
        if icon and not s.get("favicon"):
            s["favicon"] = icon
            changed += 1
    remaining = len(todo_all) - len(cache)
    print(f"[icons] cache_size={len(cache)} remaining={remaining} filled={changed}", flush=True)
    return changed


def normalize_catalog_fields(stations: list[dict]) -> int:
    """清理补全写入的 URL 并补齐派生字段（幂等）。"""
    changed = 0
    for s in stations:
        before = dict(s)
        # 在线补全（COOL / Radio Browser / 官网图标）拿到的原始 URL 同样要过 P1 清洗规则，
        # 否则会把 HTML 实体、fragment 或图片/台标地址带进已发布目录。
        if "favicon" in s:
            favicon = clean_url(str(s.get("favicon") or ""))
            if s.get("favicon") != favicon:
                s["favicon"] = favicon
        home_original = str(s.get("homepage") or "")
        home_clean = clean_url(home_original)
        if home_clean and homepage_suspect_reason(home_clean, str(s.get("favicon") or "")):
            if not str(s.get("homepage_raw") or "").strip():
                s["homepage_raw"] = home_original or home_clean
            s["homepage"] = ""
        elif home_clean:
            if home_original != home_clean:
                s["homepage"] = home_clean
        elif home_original:
            s["homepage"] = ""
        if isinstance(s.get("alt_urls"), list):
            main_url = str(s.get("url_resolved") or "")
            cleaned_alts: list[str] = []
            for alt in s["alt_urls"]:
                c = clean_url(str(alt))
                if c and c != main_url and c not in cleaned_alts:
                    cleaned_alts.append(c)
            if not cleaned_alts:
                s.pop("alt_urls", None)
            elif cleaned_alts != s["alt_urls"]:
                s["alt_urls"] = cleaned_alts
        url = str(s.get("url_resolved") or "")
        codec, action = normalize_codec(str(s.get("codec") or ""), url)
        if action or codec != str(s.get("codec") or ""):
            s["codec"] = codec
        bitrate, invalid = normalize_bitrate(s.get("bitrate", 0))
        if invalid or s.get("bitrate") != bitrate:
            s["bitrate"] = bitrate
        raw_cc = str(s.get("country_code") or "").strip().upper()
        cc = raw_cc if (len(raw_cc) == 2 and raw_cc.isalpha()) else country_code_for(str(s.get("country") or ""))
        if cc:
            if s.get("country_code") != cc:
                s["country_code"] = cc
        elif "country_code" in s:
            s.pop("country_code", None)
        if "language" in s:
            lang = normalize_language(s.get("language"))
            if lang:
                if s.get("language") != lang:
                    s["language"] = lang
            else:
                s.pop("language", None)
        if s != before:
            changed += 1
    return changed


def coverage(stations: list[dict]) -> dict:
    out = {}
    for k in ("favicon", "homepage", "country", "country_code", "language", "city", "codec", "bitrate", "alt_urls",
              "epg_config", "now_playing_config", "meta_type", "lyrics_offset_ms", "hq"):
        if k == "hq":
            out[k] = sum(1 for s in stations if s.get(k))
        elif k == "lyrics_offset_ms":
            out[k] = sum(1 for s in stations if int(s.get(k) or 0) > 0)
        elif k == "bitrate":
            out[k] = sum(1 for s in stations if int(s.get(k) or 0) > 0)
        elif k in ("alt_urls", "epg_config", "now_playing_config"):
            out[k] = sum(1 for s in stations if bool(s.get(k)))
        else:
            out[k] = sum(1 for s in stations if str(s.get(k) or "").strip())
    return out


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default=str(DEFAULT_OUT))
    ap.add_argument("--report", default=str(DEFAULT_REPORT))
    ap.add_argument("--skip-cool", action="store_true")
    ap.add_argument("--skip-rb", action="store_true")
    ap.add_argument("--skip-icons", action="store_true")
    ap.add_argument("--icon-workers", type=int, default=12)
    ap.add_argument("--icon-limit", type=int, default=0)
    ap.add_argument("--icon-cache", default=str(REPO / "out" / "radio-icon-cache.json"))
    ap.add_argument("--icon-seconds", type=float, default=0)
    args = ap.parse_args()

    t0 = time.time()
    original = json.loads(SEED.read_text(encoding="utf-8"))
    stations = [dict(s) for s in original]
    print(f"seed stations={len(stations)}")
    before = coverage(stations)

    # 1) COOL 目录：中文台/港台/国际台的配置、台标、城市
    cool_by_sid = {}
    if not args.skip_cool:
        try:
            cool, cool_count = load_cool(cool_by_sid)
            n = apply_cool(stations, cool, cool_by_sid)
            print(f"[cool] rows={cool_count} stations_changed={n}")
        except Exception as exc:  # noqa: BLE001
            print(f"[cool] skipped: {exc}", file=sys.stderr)

    # 2) Radio Browser：按 uuid / URL 补齐公开目录字段
    if not args.skip_rb:
        try:
            rb = fetch_radio_browser(stations)
            n = apply_rb(stations, rb)
            print(f"[rb] stations_changed={n}")
        except Exception as exc:  # noqa: BLE001
            print(f"[rb] skipped: {exc}", file=sys.stderr)

    # 3) 根据播放地址推断编码与码率，并校验 codec/bitrate/language/country_code
    n = infer_stream_fields(stations)
    n2 = normalize_catalog_fields(stations)
    print(f"[infer] stations_changed={n} normalized={n2}")

    # 4) 官网图标解析：补齐剩余 favicon
    if not args.skip_icons:
        n = fill_favicons_from_sites(
            stations, workers=args.icon_workers, limit=args.icon_limit,
            cache_path=args.icon_cache, max_seconds=args.icon_seconds)
        print(f"[icons] stations_changed={n}", flush=True)

    # 4b) 图标解析写入的原始 URL 也过一遍 P1 清洗，确保发布的目录能通过 radio_validate。
    n3 = normalize_catalog_fields(stations)
    if n3:
        print(f"[normalize] stations_changed={n3}", flush=True)

    # 5) 生成稀疏增量：只包含相对内置种子发生变化的字段。
    delta = []
    for src, cur in zip(original, stations):
        item = {}
        for field in DELTA_FIELDS:
            if cur.get(field) != src.get(field):
                item[field] = cur.get(field)
        if item:
            item = {"stationuuid": cur["stationuuid"], **item}
            delta.append(item)

    generated_at = dt.datetime.now(dt.timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")
    doc = {
        "schema": 1,
        "generatedAt": generated_at,
        "total": len(stations),
        "enriched": len(delta),
        "stations": delta,
    }
    out = pathlib.Path(args.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(doc, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    # 轻量更新时间文件：客户端先读它，和本地 generatedAt 不一致才下载完整增量包。
    version_out = out.with_name("radio-catalog-version.json")
    version_out.write_text(
        json.dumps({"schema": 1, "generatedAt": generated_at, "file": out.name}, ensure_ascii=False, separators=(",", ":")),
        encoding="utf-8",
    )
    # 完整在线目录：App 不再内置 catalog_seed.json，首次/更新时拉取整份目录并落本地缓存。
    full_out = out.with_name("radio-catalog-full.json")
    full_out.write_text(
        json.dumps(stations, ensure_ascii=False, separators=(",", ":")),
        encoding="utf-8",
    )
    out.with_name("radio-catalog-full-version.json").write_text(
        json.dumps({"schema": 1, "generatedAt": generated_at, "file": full_out.name}, ensure_ascii=False, separators=(",", ":")),
        encoding="utf-8",
    )
    after = coverage(stations)
    report = {
        "generatedAt": generated_at,
        "seedBytes": SEED.stat().st_size,
        "deltaBytes": out.stat().st_size,
        "deltaStations": len(delta),
        "elapsedSec": round(time.time() - t0, 1),
        "before": before,
        "after": after,
    }
    pathlib.Path(args.report).parent.mkdir(parents=True, exist_ok=True)
    pathlib.Path(args.report).write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps(report, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())


