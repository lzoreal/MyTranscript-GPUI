#!/usr/bin/env python3
"""电台目录共享的数据质量规则（P1 清洗、补全、探测脚本共用，仅标准库）。

规则来源：P0 只读审计（radio-audit-summary.md）与用户确认的清洗边界：
- URL / favicon 解码带分号的 HTML 实体、去掉 fragment，不自动改 http/https；
- homepage 指向图片/台标 CDN、图片后缀或与 favicon 完全相同时置空，原值另存 homepage_raw；
- country_code 用保守的 ISO alpha-2 别名表映射，缺失留空；
- language 取上游字段并统一为逗号分隔的小写名称，缺失留空；
- codec 的 UNKNOWN/空值按 URL 推断，bitrate 只接受 0..1024。
"""
from __future__ import annotations

import hashlib
import html
import json
import pathlib
import re
import unicodedata
import urllib.parse

REPO = pathlib.Path(__file__).resolve().parent.parent
ISO2_PATH = pathlib.Path(__file__).resolve().parent / "radio_country_iso2.json"

IMG_OR_LOGO_HOST_RE = re.compile(
    r"^(?:encrypted-tbn\d*\.gstatic\.com|play-lh\.googleusercontent\.com|upload\.wikimedia\.org|"
    r".*\.tunein\.com|.*\.mytuner\.mobi|pic\.qingting\.fm|pic\.qtfm\.cn|bkimg\.cdn\.bcebos\.com|"
    r"static\.wixstatic\.com|static-media\.streema\.com|cdn\.onlineradiobox\.com|resources\.live24\.gr|"
    r"i\.iheart\.com|i\.ibb\.co|pbs\.twimg\.com|imagev2\.xmcdn\.com|radcap\.ru)$",
    re.I,
)
IMG_EXT_RE = re.compile(r"\.(?:png|jpe?g|webp|gif|svg|bmp)(?:[?#]|$)", re.I)
# 只解码带分号的 HTML 实体，避免 html.unescape 把 URL 查询串里的 "&par=1" 当成无分号实体。
ENTITY_RE = re.compile(r"&(?:#[0-9]+|#x[0-9a-f]+|[a-z][a-z0-9]+);", re.I)
CODEC_BY_EXT = (
    (".m3u8", "HLS"),
    (".mp3", "MP3"),
    (".aac", "AAC"),
    (".ogg", "OGG"),
    (".opus", "OPUS"),
    (".flac", "FLAC"),
    (".m4a", "AAC"),
)
MAX_BITRATE = 1024


def load_iso_names() -> dict[str, list[str]]:
    try:
        raw = json.loads(ISO2_PATH.read_text(encoding="utf-8"))
    except Exception:
        return {}
    return raw if isinstance(raw, dict) else {}


def norm_alias_key(raw: str) -> str:
    s = unicodedata.normalize("NFKD", raw or "")
    s = "".join(ch for ch in s if not unicodedata.combining(ch))
    s = s.replace("’", "'").replace("`", "'").casefold()
    s = s.replace("&", " and ")
    s = re.sub(r"[^a-z0-9\u4e00-\u9fff]+", " ", s)
    return re.sub(r"\s+", " ", s).strip()


COUNTRY_MAP: dict[str, str] = {}
for _iso2, _names in load_iso_names().items():
    for _name in list(_names) + [_iso2]:
        COUNTRY_MAP[norm_alias_key(_name)] = _iso2


def country_code_for(raw: str) -> str:
    return COUNTRY_MAP.get(norm_alias_key(raw), "")


def decode_html_entities(text: str, rounds: int = 3) -> str:
    out = text or ""
    for _ in range(rounds):
        if "&" not in out:
            return out
        nxt = ENTITY_RE.sub(lambda m: html.unescape(m.group(0)), out)
        if nxt == out:
            return out
        out = nxt
    return out


def strip_fragment(url: str) -> str:
    return (url or "").split("#", 1)[0]


def clean_url(raw: str) -> str:
    return strip_fragment(decode_html_entities(raw or "").strip()).strip()


def is_http_url(raw: str) -> bool:
    text = (raw or "").strip()
    if not text or any(ord(ch) < 0x20 or ch.isspace() for ch in text):
        return False
    try:
        p = urllib.parse.urlsplit(text)
        return p.scheme.lower() in ("http", "https") and bool(p.hostname)
    except Exception:
        return False


def homepage_key(raw: str) -> str:
    text = (raw or "").strip().casefold()
    text = re.sub(r"^https?://", "", text)
    text = re.sub(r"^www\.", "", text)
    return text.rstrip("/")


def homepage_suspect_reason(homepage: str, favicon: str) -> str:
    """返回 homepage 语义异常原因（host/ext/equals_favicon），正常返回空串。"""
    home = (homepage or "").strip()
    if not home:
        return ""
    try:
        parts = urllib.parse.urlsplit(home)
        host = (parts.hostname or "").lower()
        path = parts.path or ""
    except Exception:
        return ""
    if IMG_OR_LOGO_HOST_RE.match(host):
        return "host"
    if IMG_EXT_RE.search(path):
        return "ext"
    fav = (favicon or "").strip().lower()
    if fav and home.lower() == fav:
        return "equals_favicon"
    return ""


def infer_codec_from_url(raw: str) -> str:
    path = (raw or "").split("#", 1)[0].split("?", 1)[0].lower()
    for ext, codec in CODEC_BY_EXT:
        if ext in path:
            return codec
    return ""


def normalize_codec(raw: str, url: str = "") -> tuple[str, str]:
    """返回 (codec, action)。action: inferred / cleared_unknown / ''。"""
    codec = (raw or "").strip().upper()
    if codec in ("", "UNKNOWN"):
        inferred = infer_codec_from_url(url)
        if inferred:
            return inferred, "inferred"
        return ("", "cleared_unknown") if codec == "UNKNOWN" else ("", "")
    return codec, ""


def normalize_language(raw) -> str:
    if raw is None:
        return ""
    if isinstance(raw, (list, tuple)):
        parts = [str(x) for x in raw]
    else:
        text = str(raw).strip()
        parts = re.split(r"[,;/|]+", text)
    seen: list[str] = []
    for part in parts:
        value = re.sub(r"\s+", " ", part).strip().lower()
        if not value or len(value) > 40:
            continue
        if value not in seen:
            seen.append(value)
    return ",".join(seen[:4])[:120]


def normalize_bitrate(value) -> tuple[int, bool]:
    """返回 (bitrate, changed_invalid)。合法范围 0..1024，其余归零。"""
    if isinstance(value, bool):
        return 0, bool(value)
    if isinstance(value, (int, float)) and float(value).is_integer():
        n = int(value)
    elif isinstance(value, str) and value.strip().lstrip("+").isdigit():
        n = int(value.strip())
    else:
        return 0, bool(value not in (None, ""))
    if 0 <= n <= MAX_BITRATE:
        return n, False
    return 0, True


def seed_fingerprint(payload: bytes) -> str:
    return hashlib.sha256(payload).hexdigest()


def update_taxonomy_hash(seed_path: pathlib.Path, taxonomy_path: pathlib.Path) -> dict | None:
    if not taxonomy_path.is_file():
        return None
    payload = seed_path.read_bytes()
    doc = json.loads(taxonomy_path.read_text(encoding="utf-8"))
    doc["seed_sha256"] = seed_fingerprint(payload)
    doc["seed_count"] = len(json.loads(payload.decode("utf-8")))
    doc["seed_bytes"] = len(payload)
    taxonomy_path.write_text(json.dumps(doc, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    return {"seed_sha256": doc["seed_sha256"], "seed_count": doc["seed_count"], "seed_bytes": doc["seed_bytes"]}
