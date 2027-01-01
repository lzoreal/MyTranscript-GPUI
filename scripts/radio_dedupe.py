#!/usr/bin/env python3
"""P2 电台目录去重合并与 ID 迁移（幂等，仅标准库）。

自动合并两类高置信重复：
1. 软 URL 相同（忽略 scheme/www/默认端口/尾斜杠/query 顺序）的主线路：同一一直播流，
   survivor 按来源优先级 + 元数据完整度择优，其余记录合并进 survivor；
2. alt_urls 命中他台主线路，且台名根词集合互相包含（差异 ≤2 个词）、国家不冲突：
   仅合并这类可判定同台，其余 alt_url 冲突保留并写入人工审核清单。

不做的事：不合并仅同名同国 / 仅同名+码率后缀的多流（可能是镜像台），只输出审核清单。
survivor 记录写入 `legacy_ids`（移除的原 ID 与更早的 legacy_ids），并生成
`assets/radio/id_migrations.json` 映射表；客户端通过 legacy_ids 兼容旧收藏/旧引用。

用法：
  python scripts/radio_dedupe.py --dry-run
  python scripts/radio_dedupe.py
"""
from __future__ import annotations

import argparse
import collections
import csv
import datetime as dt
import json
import pathlib
import re
import sys
import unicodedata
import urllib.parse

SCRIPT_DIR = pathlib.Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

from radio_quality import is_http_url, update_taxonomy_hash  # noqa: E402

REPO = SCRIPT_DIR.parent
DEFAULT_SEED = REPO / "assets" / "radio" / "catalog_seed.json"
DEFAULT_TAXONOMY = REPO / "assets" / "radio" / "taxonomy.json"
DEFAULT_MIGRATIONS = REPO / "assets" / "radio" / "id_migrations.json"
DEFAULT_REPORT = REPO / "out" / "radio-dedupe-report.json"
DEFAULT_REVIEW = REPO / "out" / "radio-duplicate-review.csv"

SOURCE_PRIORITY = {"cooltv": 0, "rb": 1, "iprd": 2, "deroverda": 3}
FIELDS_IF_MISSING = (
    "favicon", "homepage", "country", "country_code", "city", "codec",
    "language", "epg_config", "now_playing_config", "meta_type",
)


def source_of(row: dict) -> str:
    sid = str(row.get("stationuuid") or "")
    if ":" not in sid:
        return "rb"
    prefix = sid.split(":", 1)[0]
    return prefix if prefix in SOURCE_PRIORITY else "other"


def url_soft_key(raw: str) -> str:
    text = (raw or "").strip()
    try:
        p = urllib.parse.urlsplit(text)
    except Exception:
        return text.lower()
    if not p.hostname:
        return text.lower()
    host = p.hostname.lower()
    if host.startswith("www."):
        host = host[4:]
    try:
        port = p.port
    except ValueError:
        port = None
    if (p.scheme.lower() == "http" and port == 80) or (p.scheme.lower() == "https" and port == 443):
        port = None
    netloc = host + (f":{port}" if port else "")
    path = re.sub(r"/{2,}", "/", p.path or "/")
    if len(path) > 1:
        path = path.rstrip("/")
    q = urllib.parse.parse_qsl(p.query, keep_blank_values=True)
    q.sort()
    query = urllib.parse.urlencode(q, doseq=True)
    return f"//{netloc}{path}" + (f"?{query}" if query else "")


def norm_name_text(raw: str) -> str:
    s = unicodedata.normalize("NFKC", raw or "").casefold()
    s = re.sub(r"[^\w]+", " ", s, flags=re.UNICODE).replace("_", " ")
    return re.sub(r"\s+", " ", s).strip()


def name_root(raw: str) -> str:
    return norm_name_text((raw or "").split("|", 1)[0])


def name_tokens(raw: str) -> set[str]:
    return set(name_root(raw).split())


def names_compatible(a: str, b: str) -> bool:
    ra, rb = name_root(a), name_root(b)
    if not ra or not rb:
        return False
    if ra == rb:
        return True
    ta, tb = set(ra.split()), set(rb.split())
    short, long_ = (ta, tb) if len(ta) <= len(tb) else (tb, ta)
    return len(short) >= 2 and short.issubset(long_) and len(long_ - short) <= 2


def countries_conflict(a: dict, b: dict) -> bool:
    ca = str(a.get("country_code") or "").strip()
    cb = str(b.get("country_code") or "").strip()
    return bool(ca and cb and ca != cb)


def station_score(row: dict) -> tuple:
    url = str(row.get("url_resolved") or "")
    source_rank = SOURCE_PRIORITY.get(source_of(row), 9)
    score = 0
    if url.lower().startswith("https://"):
        score += 3
    if str(row.get("favicon") or "").strip():
        score += 1
    if str(row.get("homepage") or "").strip():
        score += 2
    if str(row.get("city") or "").strip():
        score += 1
    if str(row.get("language") or "").strip():
        score += 2
    if int(row.get("bitrate") or 0) > 0:
        score += 1
    if str(row.get("codec") or "").strip():
        score += 1
    if row.get("alt_urls"):
        score += 1
    if str(row.get("epg_config") or "").strip():
        score += 3
    if str(row.get("now_playing_config") or "").strip():
        score += 2
    if row.get("hq"):
        score += 1
    if row.get("lyrics_offset_ms"):
        score += 1
    # source_rank 优先（越小越好），同来源比完整度，最后按名称/ID 稳定排序。
    return (source_rank, -score, -len(str(row.get("name") or "")), str(row.get("stationuuid") or ""))


def merge_into(survivor: dict, loser: dict, stats: dict) -> None:
    for field in FIELDS_IF_MISSING:
        if not str(survivor.get(field) or "").strip() and str(loser.get(field) or "").strip():
            survivor[field] = loser[field]
    if not survivor.get("homepage_raw") and str(loser.get("homepage_raw") or "").strip():
        survivor["homepage_raw"] = loser["homepage_raw"]
    if not int(survivor.get("bitrate") or 0) and int(loser.get("bitrate") or 0) > 0:
        survivor["bitrate"] = loser["bitrate"]
    if not int(survivor.get("lyrics_offset_ms") or 0) and int(loser.get("lyrics_offset_ms") or 0) > 0:
        survivor["lyrics_offset_ms"] = loser["lyrics_offset_ms"]
    if loser.get("hq"):
        survivor["hq"] = True

    alts: list[str] = []
    for value in list(survivor.get("alt_urls") or []) + [loser.get("url_resolved")] + list(loser.get("alt_urls") or []):
        u = str(value or "").strip()
        if not u or u == str(survivor.get("url_resolved") or "") or not is_http_url(u):
            continue
        if u not in alts:
            alts.append(u)
    # 软 URL 相同的组里，loser 主线路只是 scheme/www/尾斜杠变体，不必塞进 alt_urls。
    if url_soft_key(loser.get("url_resolved") or "") == url_soft_key(survivor.get("url_resolved") or ""):
        alts = [u for u in alts if url_soft_key(u) != url_soft_key(survivor.get("url_resolved") or "")]
    if len(alts) > 6:
        stats["alt_urls_overflow_dropped"] += len(alts) - 6
        alts = alts[:6]
    if alts:
        survivor["alt_urls"] = alts
    else:
        survivor.pop("alt_urls", None)

    survivor_id = str(survivor.get("stationuuid") or "")
    legacy = [str(x) for x in (survivor.get("legacy_ids") or []) if str(x).strip()]
    for old in [str(loser.get("stationuuid") or "")] + [str(x) for x in (loser.get("legacy_ids") or [])]:
        old = old.strip()
        if old and old != survivor_id and old not in legacy:
            legacy.append(old)
    if legacy:
        survivor["legacy_ids"] = legacy


def pick_survivor(rows: list[dict]) -> dict:
    return sorted(rows, key=station_score)[0]


def build_review(groups: list[tuple[str, list[dict]]], alt_skipped: list[tuple[dict, dict, str]]) -> list[dict]:
    out = []
    for reason, rows in groups:
        for row in rows:
            others = [str(r.get("stationuuid") or "") for r in rows
                      if str(r.get("stationuuid") or "") != str(row.get("stationuuid") or "")]
            out.append({
                "reason": reason,
                "stationuuid": row.get("stationuuid", ""),
                "name": row.get("name", ""),
                "country": row.get("country", ""),
                "country_code": row.get("country_code", ""),
                "url_resolved": row.get("url_resolved", ""),
                "source": source_of(row),
                "matched_with": " | ".join(others[:8]),
            })
    for a, b, alt in alt_skipped:
        out.append({
            "reason": "alt_url_skipped",
            "stationuuid": a.get("stationuuid", ""),
            "name": a.get("name", ""),
            "country": a.get("country", ""),
            "country_code": a.get("country_code", ""),
            "url_resolved": a.get("url_resolved", ""),
            "source": source_of(a),
            "matched_with": f"{b.get('stationuuid', '')} | {alt}",
        })
    return out


def dedupe_rows(rows: list[dict], migrations: dict[str, str] | None = None, stats: dict | None = None,
                review_groups: dict | None = None) -> tuple[list[dict], dict[str, str]]:
    """原地合并并返回 (保留行列表, old→new 映射)。stats/review_groups 可选收集统计。"""
    stats = stats if stats is not None else collections.Counter()
    review_groups = review_groups if review_groups is not None else collections.defaultdict(list)
    mappings = dict(migrations or {})

    # 1) 软 URL 组（主线路完全指向同一个流）
    by_soft: dict[str, list[dict]] = collections.defaultdict(list)
    for row in rows:
        by_soft[url_soft_key(row.get("url_resolved") or "")].append(row)
    removed: set[str] = set()
    for key, members in by_soft.items():
        if len(members) <= 1 or not key:
            continue
        survivor = pick_survivor(members)
        sid = str(survivor.get("stationuuid") or "")
        for loser in members:
            lid = str(loser.get("stationuuid") or "")
            if lid == sid:
                continue
            merge_into(survivor, loser, stats)
            removed.add(lid)
            mappings[lid] = sid
            stats["url_soft_groups_merged"] += 1
            stats["url_soft_rows_removed"] += 1
        if len(members) > 2:
            stats["url_soft_groups_merging_3plus"] += 1

    active = [row for row in rows if str(row.get("stationuuid") or "") not in removed]
    active_by_soft: dict[str, dict] = {}
    for row in active:
        active_by_soft.setdefault(url_soft_key(row.get("url_resolved") or ""), row)

    # 2) alt_urls 指向其他在用主线路：仅合并可判定同台的（名称词集合包含 + 国家不冲突）。
    alt_candidates: list[tuple[dict, dict, str]] = []
    for row in active:
        rid = str(row.get("stationuuid") or "")
        for alt in row.get("alt_urls") or []:
            other = active_by_soft.get(url_soft_key(str(alt)))
            if other is None or str(other.get("stationuuid") or "") == rid:
                continue
            alt_candidates.append((row, other, str(alt)))
    seen_pairs: set[tuple[str, str]] = set()
    for a, b, alt in alt_candidates:
        pair = tuple(sorted((str(a.get("stationuuid") or ""), str(b.get("stationuuid") or ""))))
        if pair in seen_pairs:
            continue
        seen_pairs.add(pair)
        aid, bid = pair
        if aid in removed or bid in removed:
            continue
        if countries_conflict(a, b) or not names_compatible(str(a.get("name") or ""), str(b.get("name") or "")):
            stats["alt_url_pairs_skipped"] += 1
            review_groups["alt_url_skipped"].append((a, b, alt))
            continue
        members = [a, b]
        survivor = pick_survivor(members)
        loser = b if survivor is a else a
        sid = str(survivor.get("stationuuid") or "")
        lid = str(loser.get("stationuuid") or "")
        merge_into(survivor, loser, stats)
        removed.add(lid)
        mappings[lid] = sid
        stats["alt_url_pairs_merged"] += 1
        stats["alt_rows_removed"] += 1
        active_by_soft.pop(url_soft_key(loser.get("url_resolved") or ""), None)

    # chain 映射：若之前迁移的旧 id 指向本次又被合并掉的 id，改指向最终 survivor。
    changed = True
    while changed:
        changed = False
        for old, new in list(mappings.items()):
            if new in mappings and mappings[new] != new:
                final = mappings[new]
                if final != new:
                    mappings[old] = final
                    changed = True
    for row in rows:
        sid = str(row.get("stationuuid") or "")
        legacy = [str(x) for x in (row.get("legacy_ids") or []) if str(x).strip()]
        for old_id, new_id in list(mappings.items()):
            if new_id == sid and old_id not in legacy and old_id != sid:
                legacy.append(old_id)
        if legacy:
            row["legacy_ids"] = legacy

    # 3) 仅同名同国 / 同名+码率后缀组：只进审核清单，不自动删除。
    by_nc: dict[tuple, list[dict]] = collections.defaultdict(list)
    by_ms: dict[tuple, list[dict]] = collections.defaultdict(list)
    for row in active:
        root = name_root(str(row.get("name") or ""))
        country = str(row.get("country_code") or row.get("country") or "").strip().casefold()
        if root and country:
            by_nc[(root, country)].append(row)
        ms_root = re.sub(r"[\(\[].*?[\)\]]", " ", root)
        ms_root = re.sub(r"\s+(?:mp3|aac|ogg|flac|hls|opus)?\s*\d{2,3}\s*(?:kbps|k)?\s*$", "", ms_root).strip()
        ms_root = re.sub(r"\s+", " ", ms_root)
        if ms_root and country and ms_root != root:
            by_ms[(ms_root, country)].append(row)
    for (root, cc), members in by_nc.items():
        if len(members) > 1:
            review_groups["name_country"].append(members)
    for (root, cc), members in by_ms.items():
        if len(members) > 1:
            review_groups["multi_stream"].append(members)

    out = [row for row in rows if str(row.get("stationuuid") or "") not in removed]
    # 移除旧 legacy_ids 里指向已删除外的重复项，并保证不包含自身。
    for row in out:
        sid = str(row.get("stationuuid") or "")
        if "legacy_ids" in row:
            clean = []
            for old in row.get("legacy_ids") or []:
                old = str(old).strip()
                if old and old != sid and old not in clean:
                    clean.append(old)
            if clean:
                row["legacy_ids"] = clean
            else:
                row.pop("legacy_ids", None)
    stats["rows_before"] = len(rows)
    stats["rows_after"] = len(out)
    return out, mappings


def main() -> int:
    ap = argparse.ArgumentParser(description="P2 电台目录去重合并与 ID 迁移")
    ap.add_argument("--seed", default=str(DEFAULT_SEED))
    ap.add_argument("--taxonomy", default=str(DEFAULT_TAXONOMY))
    ap.add_argument("--migrations", default=str(DEFAULT_MIGRATIONS))
    ap.add_argument("--report", default=str(DEFAULT_REPORT))
    ap.add_argument("--review", default=str(DEFAULT_REVIEW))
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()

    seed_path = pathlib.Path(args.seed).resolve()
    taxonomy_path = pathlib.Path(args.taxonomy).resolve()
    migrations_path = pathlib.Path(args.migrations).resolve()
    rows = json.loads(seed_path.read_text(encoding="utf-8"))
    if not isinstance(rows, list):
        print("seed must be a JSON array", file=sys.stderr)
        return 1
    existing_mappings: dict[str, str] = {}
    if migrations_path.is_file():
        try:
            doc = json.loads(migrations_path.read_text(encoding="utf-8"))
            raw = doc.get("mappings") if isinstance(doc, dict) else {}
            if isinstance(raw, dict):
                existing_mappings = {str(k): str(v) for k, v in raw.items() if str(k) != str(v)}
        except Exception:
            existing_mappings = {}

    stats = collections.Counter()
    review_groups: dict = collections.defaultdict(list)
    out_rows, mappings = dedupe_rows(rows, existing_mappings, stats, review_groups)
    changed = len(out_rows) != len(rows) or bool(stats.get("url_soft_rows_removed") or stats.get("alt_rows_removed"))
    review = build_review(
        [(reason, members) for reason, groups in review_groups.items()
         if reason in ("name_country", "multi_stream") for members in groups],
        review_groups.get("alt_url_skipped", []),
    )

    payload = json.dumps(out_rows, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    report = {
        "schema": 1,
        "dryRun": bool(args.dry_run),
        "changed": changed,
        "seed": str(seed_path),
        "seedBytes": len(payload),
        "stats": dict(stats),
        "review": {
            "name_country_groups": len(review_groups.get("name_country", [])),
            "multi_stream_groups": len(review_groups.get("multi_stream", [])),
            "alt_url_skipped_pairs": len(review_groups.get("alt_url_skipped", [])),
            "rows": len(review),
        },
        "migrationsBefore": len(existing_mappings),
        "migrationsAfter": len(mappings),
    }
    if not args.dry_run:
        if changed:
            tmp = seed_path.with_name(seed_path.name + ".tmp")
            tmp.write_bytes(payload)
            tmp.replace(seed_path)
            report["taxonomy"] = update_taxonomy_hash(seed_path, taxonomy_path)
            doc = {
                "schema": 1,
                "generatedAt": dt.datetime.now(dt.timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z"),
                "count": len(mappings),
                "mappings": dict(sorted(mappings.items())),
            }
            tmp = migrations_path.with_name(migrations_path.name + ".tmp")
            tmp.write_text(json.dumps(doc, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
            tmp.replace(migrations_path)
        report_path = pathlib.Path(args.report)
        report_path.parent.mkdir(parents=True, exist_ok=True)
        report_path.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
        review_path = pathlib.Path(args.review)
        review_path.parent.mkdir(parents=True, exist_ok=True)
        with review_path.open("w", encoding="utf-8", newline="") as f:
            fields = ["reason", "stationuuid", "name", "country", "country_code", "url_resolved", "source", "matched_with"]
            w = csv.DictWriter(f, fieldnames=fields)
            w.writeheader()
            w.writerows(review)
    print(json.dumps({k: v for k, v in report.items() if k != "taxonomy"}, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
