#!/usr/bin/env python3
"""P1 电台目录只读校验（不修改任何文件，供 CI 与本地门禁使用）。

用法：
  python scripts/radio_validate.py
  python scripts/radio_validate.py --seed out/radio-catalog-full.json --skip-taxonomy-meta
"""
from __future__ import annotations

import argparse
import collections
import hashlib
import json
import pathlib
import sys

SCRIPT_DIR = pathlib.Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

from radio_quality import (  # noqa: E402
    MAX_BITRATE,
    country_code_for,
    homepage_suspect_reason,
    is_http_url,
    normalize_language,
)

REPO = SCRIPT_DIR.parent
DEFAULT_SEED = REPO / "assets" / "radio" / "catalog_seed.json"
DEFAULT_TAXONOMY = REPO / "assets" / "radio" / "taxonomy.json"


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--seed", default=str(DEFAULT_SEED))
    ap.add_argument("--taxonomy", default=str(DEFAULT_TAXONOMY))
    ap.add_argument("--skip-taxonomy-meta", action="store_true")
    ap.add_argument("--min-count", type=int, default=36000)
    args = ap.parse_args()

    seed_path = pathlib.Path(args.seed).resolve()
    errors: list[str] = []
    payload = seed_path.read_bytes()
    rows = json.loads(payload.decode("utf-8"))
    if not isinstance(rows, list):
        print("seed must be a JSON array", file=sys.stderr)
        return 1
    if len(rows) < args.min_count:
        errors.append(f"row count {len(rows)} < {args.min_count}")

    ids: set[str] = set()
    urls: set[str] = set()
    legacy_owner: dict[str, str] = {}
    stats = collections.Counter()
    for i, row in enumerate(rows):
        if not isinstance(row, dict):
            errors.append(f"row {i}: not an object")
            continue
        sid = str(row.get("stationuuid") or "").strip()
        name = str(row.get("name") or "").strip()
        url = str(row.get("url_resolved") or "").strip()
        if not sid:
            errors.append(f"row {i}: empty stationuuid")
        elif sid in ids:
            errors.append(f"row {i}: duplicate stationuuid {sid}")
        else:
            ids.add(sid)
        if not name:
            errors.append(f"row {i}: empty name")
        if not is_http_url(url):
            errors.append(f"{sid or i}: invalid url_resolved {url!r}")
        elif "#" in url or "&amp;" in url.lower():
            errors.append(f"{sid or i}: uncleaned url_resolved {url!r}")
        if url:
            low = url.lower()
            if low in urls:
                errors.append(f"{sid or i}: duplicate url_resolved {url!r}")
            urls.add(low)
        homepage = str(row.get("homepage") or "")
        if homepage:
            if not is_http_url(homepage):
                errors.append(f"{sid or i}: invalid homepage {homepage!r}")
            reason = homepage_suspect_reason(homepage, str(row.get("favicon") or ""))
            if reason:
                errors.append(f"{sid or i}: suspect homepage ({reason})")
        for field in ("favicon", "homepage"):
            value = str(row.get(field) or "")
            if "&amp;" in value.lower() or "#" in value:
                errors.append(f"{sid or i}: uncleaned {field} {value!r}")
        for alt in row.get("alt_urls") or []:
            if not is_http_url(str(alt)):
                errors.append(f"{sid or i}: invalid alt_url {alt!r}")
            if str(alt) == url:
                errors.append(f"{sid or i}: alt_url equals primary url")
        cc = str(row.get("country_code") or "")
        if cc:
            if len(cc) != 2 or not cc.isalpha() or cc != cc.upper():
                errors.append(f"{sid or i}: invalid country_code {cc!r}")
            expected_cc = country_code_for(str(row.get("country") or ""))
            if expected_cc and expected_cc != cc:
                errors.append(f"{sid or i}: country_code {cc} != mapped {expected_cc}")
            stats["country_code"] += 1
        lang = row.get("language")
        if lang is not None:
            if not isinstance(lang, str) or lang != normalize_language(lang) or not lang:
                errors.append(f"{sid or i}: invalid language {lang!r}")
            else:
                stats["language"] += 1
        codec = str(row.get("codec") or "").strip()
        if codec == "UNKNOWN" or codec != codec.upper():
            errors.append(f"{sid or i}: invalid codec {codec!r}")
        bitrate = row.get("bitrate", 0)
        if not isinstance(bitrate, int) or isinstance(bitrate, bool) or not (0 <= bitrate <= MAX_BITRATE):
            errors.append(f"{sid or i}: invalid bitrate {bitrate!r}")
        if not row.get("categories") or not row.get("subcategories") or not str(row.get("tags") or "").strip():
            errors.append(f"{sid or i}: missing classification/tags")
        for legacy in row.get("legacy_ids") or []:
            legacy = str(legacy).strip()
            if not legacy or legacy == sid:
                errors.append(f"{sid or i}: invalid legacy_id {legacy!r}")
                continue
            if legacy in ids:
                errors.append(f"{sid or i}: legacy_id {legacy} collides with live id")
            owner = legacy_owner.get(legacy)
            if owner and owner != sid:
                errors.append(f"{sid or i}: legacy_id {legacy} also owned by {owner}")
            legacy_owner[legacy] = sid
            stats["legacy_ids"] += 1
        if str(row.get("homepage_raw") or "").strip():
            stats["homepage_raw"] += 1
        if not str(row.get("country") or "").strip():
            stats["empty_country"] += 1

    if not args.skip_taxonomy_meta:
        taxonomy_path = pathlib.Path(args.taxonomy).resolve()
        if not taxonomy_path.is_file():
            errors.append(f"taxonomy not found: {taxonomy_path}")
        else:
            doc = json.loads(taxonomy_path.read_text(encoding="utf-8"))
            sha = hashlib.sha256(payload).hexdigest()
            if doc.get("seed_sha256") != sha:
                errors.append("taxonomy.seed_sha256 mismatch")
            if doc.get("seed_count") != len(rows):
                errors.append(f"taxonomy.seed_count {doc.get('seed_count')} != {len(rows)}")
            if doc.get("seed_bytes") != len(payload):
                errors.append(f"taxonomy.seed_bytes {doc.get('seed_bytes')} != {len(payload)}")
            allowed = {c.get("id") for c in doc.get("categories") or [] if isinstance(c, dict)}
            allowed_subs = {
                s.get("id")
                for c in doc.get("categories") or []
                if isinstance(c, dict)
                for s in c.get("children") or []
                if isinstance(s, dict)
            }
            for row in rows:
                if not isinstance(row, dict):
                    continue
                sid = str(row.get("stationuuid") or "")
                for cat in row.get("categories") or []:
                    if cat not in allowed:
                        errors.append(f"{sid}: unknown category {cat!r}")
                for sub in row.get("subcategories") or []:
                    if sub not in allowed_subs:
                        errors.append(f"{sid}: unknown subcategory {sub!r}")

    if errors:
        print(f"radio catalog validation failed: {len(errors)} error(s)", file=sys.stderr)
        for err in errors[:40]:
            print(f"  - {err}", file=sys.stderr)
        if len(errors) > 40:
            print(f"  ... {len(errors) - 40} more", file=sys.stderr)
        return 1
    print(json.dumps({
        "ok": True,
        "seed": str(seed_path),
        "rows": len(rows),
        "bytes": len(payload),
        "sha256": hashlib.sha256(payload).hexdigest(),
        "stats": dict(stats),
    }, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
