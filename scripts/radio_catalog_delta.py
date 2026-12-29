#!/usr/bin/env python3
"""Build the incremental radio-catalog delta between the last published full
catalog and the freshly generated full catalog.

Outputs:
  - radio-catalog-delta-<from>__<to>.json  (only when station data changed)
  - radio-catalog-full-version.json        (generatedAt + deltas chain)

The version file keeps the most recent MAX_DELTAS edges. Clients start from
their local hosted_at and follow from -> to until they reach generatedAt; if a
client is too old for the retained chain it falls back to the full catalog.
"""
from __future__ import annotations

import argparse
import json
import pathlib
import re

MAX_DELTAS = 24


def load_json(path: pathlib.Path):
    return json.loads(path.read_text(encoding="utf-8"))


def station_id(row: dict) -> str:
    return str(row.get("stationuuid") or row.get("id") or "").strip()


def canonical(row: dict) -> str:
    return json.dumps(row, ensure_ascii=False, sort_keys=True, separators=(",", ":"))


def slug(timestamp: str) -> str:
    return re.sub(r"[^0-9A-Za-z]+", "", timestamp) or "unknown"


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--base", required=True, help="previous published radio-catalog-full.json")
    ap.add_argument("--next", required=True, help="newly generated radio-catalog-full.json")
    ap.add_argument("--prev-version", required=True, help="previous published full version json")
    ap.add_argument("--out-dir", required=True)
    args = ap.parse_args()

    base_path = pathlib.Path(args.base)
    next_path = pathlib.Path(args.next)
    prev_version_path = pathlib.Path(args.prev_version)
    out_dir = pathlib.Path(args.out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)
    version_out = out_dir / "radio-catalog-full-version.json"

    prev_doc = load_json(prev_version_path) if prev_version_path.is_file() else None
    next_stations = load_json(next_path)
    next_generated = str((prev_doc or {}).get("generatedAt") or "").strip()

    # radio_enrich.py already wrote a fresh version document; read its generatedAt.
    fresh_version_path = out_dir / "radio-catalog-full-version.json"
    if fresh_version_path.is_file():
        fresh = load_json(fresh_version_path)
        fresh_generated = str(fresh.get("generatedAt") or "").strip()
        if fresh_generated:
            next_generated = fresh_generated

    if not base_path.is_file() or prev_doc is None:
        version_out.write_text(
            json.dumps(
                {
                    "schema": 1,
                    "generatedAt": next_generated,
                    "file": "radio-catalog-full.json",
                    "deltas": [],
                },
                ensure_ascii=False,
                separators=(",", ":"),
            ),
            encoding="utf-8",
        )
        print("No previous catalog; published full snapshot without delta.")
        return 0

    prev_generated = str(prev_doc.get("generatedAt") or "").strip()
    if not prev_generated or not next_generated:
        raise SystemExit("missing generatedAt in version documents")

    prev_stations = load_json(base_path)
    if canonical(prev_stations) == canonical(next_stations):
        # 内容完全一致：保留旧时间戳与旧字节，避免每周制造一次无意义的“更新时间”。
        next_path.write_bytes(base_path.read_bytes())
        version_out.write_text(
            json.dumps(prev_doc, ensure_ascii=False, separators=(",", ":")),
            encoding="utf-8",
        )
        print(
            json.dumps(
                {
                    "changed": False,
                    "generatedAt": prev_generated,
                    "deltas": len(prev_doc.get("deltas") or []),
                },
                ensure_ascii=False,
            )
        )
        return 0

    old_by_id = {}
    for row in prev_stations:
        sid = station_id(row)
        if sid:
            old_by_id[sid] = row
    new_by_id = {}
    changed = []
    for row in next_stations:
        sid = station_id(row)
        if not sid:
            continue
        new_by_id[sid] = row
        old = old_by_id.get(sid)
        if old is None or canonical(old) != canonical(row):
            changed.append(row)
    removed = sorted(sid for sid in old_by_id if sid not in new_by_id)

    delta_name = f"radio-catalog-delta-{slug(prev_generated)}__{slug(next_generated)}.json"
    delta_doc = {
        "schema": 1,
        "from": prev_generated,
        "to": next_generated,
        "stations": changed,
        "removed": removed,
    }
    delta_path = out_dir / delta_name
    delta_path.write_text(
        json.dumps(delta_doc, ensure_ascii=False, separators=(",", ":")),
        encoding="utf-8",
    )

    deltas = list(prev_doc.get("deltas") or [])
    deltas.append({"from": prev_generated, "to": next_generated, "file": delta_name})
    # 保持链尾完整，最多保留最近 MAX_DELTAS 段；过旧客户端会自动回退整份目录。
    deltas = deltas[-MAX_DELTAS:]
    version_out.write_text(
        json.dumps(
            {
                "schema": 1,
                "generatedAt": next_generated,
                "file": "radio-catalog-full.json",
                "deltas": deltas,
            },
            ensure_ascii=False,
            separators=(",", ":"),
        ),
        encoding="utf-8",
    )
    print(
        json.dumps(
            {
                "changed": True,
                "from": prev_generated,
                "to": next_generated,
                "deltaFile": delta_name,
                "deltaBytes": delta_path.stat().st_size,
                "changedStations": len(changed),
                "removedStations": len(removed),
                "fullBytes": next_path.stat().st_size,
                "deltas": len(deltas),
            },
            ensure_ascii=False,
        )
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())