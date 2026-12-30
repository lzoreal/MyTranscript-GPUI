#!/usr/bin/env python3
"""一次性回填共享种子的 `language` 字段（后续由 radio_enrich.py 每周在线补齐）。

只从 Radio Browser 匹配已有 stationuuid / 直播流 URL，只补缺失的 language，不增删记录。
Radio Browser 的 `/json/stations/byuuid?uuids=...` 支持批量查询，80 个 UUID 一批，
避免 80 页 ×1000 条全量分页的高延迟。
"""
from __future__ import annotations

import argparse
import concurrent.futures as futures
import json
import pathlib
import random
import sys
import time
import urllib.parse
import urllib.request

SCRIPT_DIR = pathlib.Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

from radio_enrich import norm_url  # noqa: E402
from radio_quality import normalize_language  # noqa: E402

REPO = SCRIPT_DIR.parent
DEFAULT_SEED = REPO / "assets" / "radio" / "catalog_seed.json"
HOSTS = ("https://de2.api.radio-browser.info", "https://de1.api.radio-browser.info")
UA = "MyTranscript-RadioEnricher/1.0 (+https://github.com/lzoreal/MyTranscript-GPUI)"
BATCH = 80
WORKERS = 8


def fetch_batch(ids: tuple[str, ...]) -> list[dict]:
    q = urllib.parse.quote(",".join(ids), safe=",")
    last = None
    for attempt in range(3):
        host = HOSTS[attempt % len(HOSTS)]
        url = f"{host}/json/stations/byuuid?uuids={q}"
        try:
            req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept": "application/json"})
            with urllib.request.urlopen(req, timeout=20) as resp:
                rows = json.loads(resp.read(4 * 1024 * 1024))
                if isinstance(rows, list):
                    return rows
        except Exception as exc:  # noqa: BLE001
            last = exc
            time.sleep(0.8 + attempt * 1.2 + random.random() * 0.4)
    print(f"[byuuid] batch of {len(ids)} failed: {last}", file=sys.stderr)
    return []


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--seed", default=str(DEFAULT_SEED))
    ap.add_argument("--min-success-ratio", type=float, default=0.8)
    args = ap.parse_args()

    seed_path = pathlib.Path(args.seed).resolve()
    rows = json.loads(seed_path.read_text(encoding="utf-8"))
    if not isinstance(rows, list):
        print("seed must be a JSON array", file=sys.stderr)
        return 1

    wanted = sorted({str(r.get("stationuuid") or "") for r in rows
                     if ":" not in str(r.get("stationuuid") or "") and str(r.get("stationuuid") or "").strip()})
    batches = [tuple(wanted[i:i + BATCH]) for i in range(0, len(wanted), BATCH)]
    print(f"[byuuid] ids={len(wanted)} batches={len(batches)}", flush=True)
    by_uuid: dict[str, dict] = {}
    by_url_lang: dict[str, str] = {}
    ok_batches = 0
    with futures.ThreadPoolExecutor(max_workers=WORKERS) as pool:
        for rows_batch in pool.map(fetch_batch, batches):
            if not rows_batch:
                continue
            ok_batches += 1
            for rec in rows_batch:
                uid = str(rec.get("stationuuid") or "").strip()
                if uid:
                    by_uuid[uid] = rec
                lang = normalize_language(rec.get("language") or rec.get("languagecodes"))
                if lang:
                    for key in (norm_url(rec.get("url_resolved") or ""), norm_url(rec.get("url") or "")):
                        if key:
                            by_url_lang.setdefault(key, lang)
            if ok_batches % 20 == 0:
                print(f"[byuuid] batches_ok={ok_batches}/{len(batches)}", flush=True)

    if batches and ok_batches / len(batches) < args.min_success_ratio:
        print(f"batches_ok={ok_batches}/{len(batches)} below threshold; abort without writing", file=sys.stderr)
        return 2

    matched = 0
    updated = 0
    for row in rows:
        uid = str(row.get("stationuuid") or "")
        rec = by_uuid.get(uid) if ":" not in uid else None
        lang = normalize_language(rec.get("language") or rec.get("languagecodes")) if rec else ""
        if not lang:
            key = norm_url(row.get("url_resolved") or "")
            lang = by_url_lang.get(key, "") if key else ""
        if rec is not None or lang:
            matched += 1
        if not lang or not row.get("name") or not row.get("url_resolved"):
            continue
        if row.get("language") != lang:
            row["language"] = lang
            updated += 1

    payload = json.dumps(rows, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    tmp = seed_path.with_name(seed_path.name + ".tmp")
    tmp.write_bytes(payload)
    tmp.replace(seed_path)
    with_lang = sum(1 for r in rows if str(r.get("language") or "").strip())
    print(json.dumps({
        "rows": len(rows),
        "batchesOk": ok_batches,
        "batches": len(batches),
        "matched": matched,
        "updated": updated,
        "languagePresent": with_lang,
        "seedBytes": len(payload),
    }, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
