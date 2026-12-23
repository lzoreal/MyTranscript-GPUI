#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""把 COOL Radio 公开目录里的结构化元数据回填到内置电台种子（幂等）。

`radio-classify.py` 只负责分类与展示标签；本脚本补齐电台播放/节目单/在播/回听所需的
目录字段，避免 17MB 种子重新联网生成时丢失这些信息：

  city                COOL 的 location（省份 / 城市 / 国家台）
  alt_urls            主线路之外的备用流地址（自动容错用）
  epg_config          COOL 的 epg_api 配置（压缩 JSON 字符串，交给通用 EPG 驱动）
  now_playing_config  COOL 的 now_playing 配置（曲名/艺人/封面提取规则）
  replay_api          往期回听接口标识
  meta_type           在播元数据解析模板（bbc / ajmide / triton / ...）
  lyrics_offset_ms    歌词对齐偏移（毫秒）
  hq                  是否高音质台

匹配方式：COOL data[] 的 `stream_url` 按 `;` 拆分后，任一地址与种子主 URL 相同即视为同一台。
用法：
  python android/scripts/radio-enrich-metadata.py \
      --cooltv out/radio_public.json
未传 --cooltv 且本地文件不存在时，自动从 https://cooltv.top/radio_public.json 下载。
"""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SEED_PATH = ROOT / "assets" / "radio" / "catalog_seed.json"
TAXONOMY_PATH = ROOT / "assets" / "radio" / "taxonomy.json"
DEFAULT_COOLTV = ROOT / "out" / "radio_public.json"
COOLTV_URL = "https://cooltv.top/radio_public.json"
COOLTV_BASE = "https://cooltv.top"

MUSIC_HINT = re.compile("音乐|流行|摇滚|爵士|电子|舞曲|古典|轻音乐|氛围|世界|怀旧|节日|乡村|嘻哈|说唱|节奏布鲁斯|另类|独立|拉丁|泰语|儿童|金曲")
NON_ALNUM = re.compile(r"[^\w]+", re.UNICODE)


def clean_text(raw) -> str:
    return re.sub(r"\s+", " ", str(raw or "").replace("\u00a0", " ")).strip()


def normalize_key(raw: str) -> str:
    return NON_ALNUM.sub(" ", clean_text(raw).lower()).strip()


def java_hash(text: str) -> int:
    h = 0
    for ch in text:
        h = (31 * h + ord(ch)) & 0xFFFFFFFF
    return h


def java_hex(text: str) -> str:
    return format(java_hash(text), "x")


def resolve_stream(raw: str) -> str:
    t = clean_text(raw)
    if not t:
        return ""
    if t.startswith("https://") or t.startswith("http://"):
        return t if valid_url(t) else ""
    if t.startswith("/") and not t.startswith("//") and len(t) > 1:
        return COOLTV_BASE + t
    return ""


def valid_url(url: str) -> bool:
    if not (url.startswith("https://") or url.startswith("http://")):
        return False
    if len(url) <= 8 or any(c.isspace() or ord(c) < 0x20 for c in url):
        return False
    host = url.split("://", 1)[1].split("/", 1)[0].split("?", 1)[0].split("#", 1)[0]
    return bool(host) and not host.startswith(":") and not host.startswith("@")


def infer_codec(url: str, exts: str) -> str:
    path = re.split(r"[?#]", url, 1)[0].lower()
    if ".m3u8" in path:
        return "HLS"
    if ".mp3" in path:
        return "MP3"
    if ".aac" in path:
        return "AAC"
    if ".ogg" in path:
        return "OGG"
    if ".flac" in path:
        return "FLAC"
    ext = (exts.split(";")[0] if exts else "").strip().lower()
    return {"m3u8": "HLS", "mp3": "MP3", "aac": "AAC", "ogg": "OGG", "flac": "FLAC"}.get(ext, "")


def infer_bitrate(url: str) -> int:
    m = re.search(r"(?:^|[^0-9])(\d{2,3})k(?:[^0-9]|$)", url, re.IGNORECASE)
    if not m:
        return 0
    n = int(m.group(1))
    return n if 16 <= n <= 640 else 0


def cooltv_tags(category: str) -> str:
    c = clean_text(category)
    if not c:
        return "music"
    tags: list[str] = []
    if re.search("新闻|财经|体育", c):
        tags += ["news", "talk"]
    elif c in ("综合", "交通", "电视", "网络"):
        tags += ["talk", "music"]
    if MUSIC_HINT.search(c) or not tags:
        tags.append("music")
    tags.append(c)
    seen = set()
    out = []
    for t in tags:
        t = t.strip()
        if t and t.lower() not in seen:
            seen.add(t.lower())
            out.append(t)
    return ", ".join(out)


def load_cooltv(path: Path, refresh: bool) -> dict:
    if not refresh and path.is_file() and path.stat().st_size > 1000:
        return json.loads(path.read_text(encoding="utf-8"))
    req = urllib.request.Request(
        COOLTV_URL,
        headers={
            "User-Agent": "MyTranscript-Android/0.1",
            "Referer": "https://cooltv.top/",
        },
    )
    with urllib.request.urlopen(req, timeout=60) as resp:
        raw = resp.read().decode("utf-8")
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(raw, encoding="utf-8")
    return json.loads(raw)


def compact_json(value) -> str:
    if value is None:
        return ""
    if isinstance(value, str):
        value = value.strip()
        return value if value.startswith("{") or value.startswith("[") else ""
    if isinstance(value, dict) and not value:
        return ""
    return json.dumps(value, ensure_ascii=False, separators=(",", ":"))


def apply_metadata(station: dict, row: dict, primary: str, resolved_streams: list[str]) -> tuple[int, int, int, int, int]:
    alt = loc = epg_n = now_n = replay_n = 0
    valid: list[str] = []
    for url in resolved_streams:
        if url == primary or url in valid:
            continue
        if url.startswith("https://") or url.startswith("http://"):
            valid.append(url)
    if valid:
        station["alt_urls"] = valid[:6]
        alt = 1

    location = clean_text(row.get("location") or row.get("city"))
    if location:
        station["city"] = location[:40]
        loc = 1

    epg = compact_json(row.get("epg_api"))
    if epg:
        station["epg_config"] = epg
        epg_n = 1

    now = compact_json(row.get("now_playing"))
    if now:
        station["now_playing_config"] = now
        now_n = 1

    replay = row.get("replay_api")
    if isinstance(replay, (str, dict)):
        replay_text = replay.strip() if isinstance(replay, str) else compact_json(replay)
        if replay_text:
            station["replay_api"] = replay_text[:500]
            replay_n = 1

    meta_type = clean_text(row.get("meta_type"))
    if meta_type:
        station["meta_type"] = meta_type[:40]

    offset = row.get("lyrics_offset_ms")
    if isinstance(offset, (int, float)) and not isinstance(offset, bool) and int(offset) > 0:
        station["lyrics_offset_ms"] = int(offset)

    if row.get("hq") is True:
        station["hq"] = True
    return alt, loc, epg_n, now_n, replay_n


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--cooltv", type=Path, default=DEFAULT_COOLTV)
    ap.add_argument("--refresh", action="store_true", help="忽略本地缓存，重新下载 COOL 目录")
    args = ap.parse_args()

    seed = json.loads(SEED_PATH.read_text(encoding="utf-8"))
    cool = load_cooltv(args.cooltv, args.refresh)
    data = cool.get("data") or []

    rows_by_stream: dict[str, dict] = {}
    row_streams: dict[int, list[str]] = {}
    for row in data:
        if not isinstance(row, dict):
            continue
        resolved = [resolve_stream(s) for s in str(row.get("stream_url") or "").split(";") if s.strip()]
        resolved = [u for u in resolved if u]
        row_streams[id(row)] = resolved
        for url in resolved:
            rows_by_stream.setdefault(url, row)

    matched = 0
    with_location = with_epg = with_now = with_replay = with_alt = 0
    for station in seed:
        if not str(station.get("stationuuid", "")).startswith("cooltv:"):
            continue
        primary = str(station.get("url_resolved") or "").strip()
        row = rows_by_stream.get(primary)
        if row is None:
            continue
        matched += 1
        a, lc, e, n, rp = apply_metadata(station, row, primary, row_streams.get(id(row), []))
        with_alt += a
        with_location += lc
        with_epg += e
        with_now += n
        with_replay += rp

    # 补齐被旧种子脚本跳过的相对代理流（/proxy/…、/api/stream/…）：补全到 cooltv.top 后加入目录。
    existing_urls: set[str] = set()
    existing_nc: set[str] = set()
    for s in seed:
        url = str(s.get("url_resolved") or "").strip().lower()
        if url:
            existing_urls.add(url)
        name_root = normalize_key(str(s.get("name") or "").split("|")[0])
        country = normalize_key(str(s.get("country") or ""))
        if name_root and country:
            existing_nc.add(f"{name_root}|{country}")

    added = 0
    for row in data:
        if not isinstance(row, dict):
            continue
        name = clean_text(row.get("name"))[:120]
        if not name:
            continue
        resolved = row_streams.get(id(row), [])
        if not resolved:
            continue
        primary = next((u for u in resolved if u.startswith("https://")), None) or next(
            (u for u in resolved if u.startswith("http://")), None
        )
        if not primary:
            continue
        lower_url = primary.lower()
        name_root = normalize_key(name.split("|")[0])
        country = clean_text(row.get("country"))
        nc_key = f"{name_root}|{normalize_key(country)}" if name_root and country else ""
        if lower_url in existing_urls or (nc_key and nc_key in existing_nc):
            continue
        existing_urls.add(lower_url)
        if nc_key:
            existing_nc.add(nc_key)

        sid = re.sub(r"[^A-Za-z0-9_.-]", "_", clean_text(row.get("sid"))).strip("_")[:32]
        id_part = f"{sid}_{java_hex(primary)}" if sid else f"h{java_hex(primary)}"
        logo = clean_text(row.get("logo"))
        favicon = logo if logo.startswith("https://") and valid_url(logo) else ""
        row_exts = str(row.get("stream_exts") or "")
        station = {
            "stationuuid": f"cooltv:{id_part}",
            "name": name,
            "url_resolved": primary,
            "tags": cooltv_tags(str(row.get("category") or "")),
            "country": country,
            "city": "",
            "favicon": favicon,
            "codec": infer_codec(primary, row_exts),
            "bitrate": infer_bitrate(primary),
            "homepage": "",
            "builtin": False,
        }
        a, lc, e, n, rp = apply_metadata(station, row, primary, resolved)
        with_alt += a
        with_location += lc
        with_epg += e
        with_now += n
        with_replay += rp
        seed.append(station)
        added += 1

    encoded = json.dumps(seed, ensure_ascii=False, separators=(",", ":"))
    SEED_PATH.write_text(encoded, encoding="utf-8")
    raw_bytes = encoded.encode("utf-8")

    taxonomy = json.loads(TAXONOMY_PATH.read_text(encoding="utf-8"))
    taxonomy["seed_sha256"] = hashlib.sha256(raw_bytes).hexdigest()
    taxonomy["seed_count"] = len(seed)
    taxonomy["seed_bytes"] = len(raw_bytes)
    TAXONOMY_PATH.write_text(json.dumps(taxonomy, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")

    print(
        f"seed={len(seed)} added_cooltv={added} matched_cooltv={matched} alt={with_alt} location={with_location} "
        f"epg={with_epg} now_playing={with_now} replay={with_replay} bytes={len(raw_bytes)}"
    )
    print(f"sha256={taxonomy['seed_sha256']}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())