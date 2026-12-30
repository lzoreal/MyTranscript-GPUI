#!/usr/bin/env python3
"""P1 电台种子数据清洗（幂等，仅标准库）。

用法：
  python scripts/radio_cleanup.py --seed assets/radio/catalog_seed.json --taxonomy assets/radio/taxonomy.json
  python scripts/radio_cleanup.py --dry-run --report out/radio-cleanup-report.json

清理内容（不改 stationuuid / 名称 / 顺序，不自动改 http/https，不删除记录）：
- url_resolved / alt_urls / favicon / homepage 解码带分号 HTML 实体并去 fragment；
- homepage 语义异常（图片/台标 CDN、图片后缀、与 favicon 相同）→ 置空，原值存 homepage_raw；
- 新增可选 country_code（保守 ISO2 映射）与 language（保留上游已有值并规范格式）；
- codec 为空/UNKNOWN 按 URL 推断，bitrate 超出 0..1024 归零；
- 更新 taxonomy.json 的 seed_sha256 / seed_count / seed_bytes。
"""
from __future__ import annotations

import argparse
import collections
import json
import pathlib
import sys

SCRIPT_DIR = pathlib.Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

from radio_quality import (  # noqa: E402
    clean_url,
    country_code_for,
    homepage_suspect_reason,
    is_http_url,
    normalize_bitrate,
    normalize_codec,
    normalize_language,
    update_taxonomy_hash,
)

REPO = SCRIPT_DIR.parent
DEFAULT_SEED = REPO / "assets" / "radio" / "catalog_seed.json"
DEFAULT_TAXONOMY = REPO / "assets" / "radio" / "taxonomy.json"
DEFAULT_REPORT = REPO / "out" / "radio-cleanup-report.json"


def clean_row(row: dict, stats: dict, samples: dict) -> bool:
    before = json.dumps(row, ensure_ascii=False, sort_keys=True, separators=(",", ":"))
    sid = str(row.get("stationuuid") or "")

    # 1) 直播流 URL：解码实体 + 去 fragment，保留原协议。
    url_raw = str(row.get("url_resolved") or "")
    url = clean_url(url_raw)
    if url != url_raw:
        if "&" in url_raw and url_raw.split("#", 1)[0] != url:
            stats["url_entities_decoded"] += 1
        if "#" in url_raw:
            stats["url_fragments_removed"] += 1
        row["url_resolved"] = url

    # 2) 备用线路同样清理，去重并去掉与主线路相同的项。
    if isinstance(row.get("alt_urls"), list):
        raw_alts = [str(x) for x in row["alt_urls"]]
        cleaned_alts = []
        for alt in raw_alts:
            c = clean_url(alt)
            if c != alt:
                stats["alt_urls_cleaned"] += 1
            if c and c != url and c not in cleaned_alts:
                cleaned_alts.append(c)
        if not cleaned_alts:
            row.pop("alt_urls", None)
        else:
            if cleaned_alts != raw_alts:
                row["alt_urls"] = cleaned_alts

    # 3) favicon：解码实体 + 去 fragment；不强行升级协议。
    if "favicon" in row:
        fav_raw = str(row.get("favicon") or "")
        fav = clean_url(fav_raw)
        if fav != fav_raw:
            if "&" in fav_raw:
                stats["favicon_entities_decoded"] += 1
            if "#" in fav_raw:
                stats["favicon_fragments_removed"] += 1
            row["favicon"] = fav

    # 4) homepage：先清理，再做语义异常判定；异常时原值存 homepage_raw。
    home_original = str(row.get("homepage") or "")
    home_clean = clean_url(home_original)
    if home_clean != home_original:
        if "&" in home_original and home_original.split("#", 1)[0] != home_clean:
            stats["homepage_entities_decoded"] += 1
        if "#" in home_original:
            stats["homepage_fragments_removed"] += 1
    favicon_now = str(row.get("favicon") or "")
    reason = homepage_suspect_reason(home_clean, favicon_now)
    if home_clean and reason:
        existing_raw = str(row.get("homepage_raw") or "")
        if not existing_raw:
            row["homepage_raw"] = home_original if home_original else home_clean
        row["homepage"] = ""
        stats["homepage_cleared"] += 1
        stats[f"homepage_cleared_{reason}"] += 1
        if len(samples["homepage_cleared"]) < 12:
            samples["homepage_cleared"].append({
                "id": sid,
                "name": row.get("name", ""),
                "homepage": home_original,
                "reason": reason,
            })
    else:
        if home_clean:
            row["homepage"] = home_clean if is_http_url(home_clean) else home_clean
        elif home_original:
            row["homepage"] = ""

    # 5) country_code：保守 ISO2 映射；已有合法值保留，缺失不写空键。
    raw_cc = str(row.get("country_code") or "").strip().upper()
    cc = raw_cc if (len(raw_cc) == 2 and raw_cc.isalpha()) else country_code_for(str(row.get("country") or ""))
    if cc:
        if row.get("country_code") != cc:
            row["country_code"] = cc
            if not raw_cc:
                stats["country_code_filled"] += 1
    else:
        row.pop("country_code", None)
        if str(row.get("country") or "").strip():
            stats["country_code_unmapped"] += 1

    # 6) language：上游已有值才保留，规范为小写逗号分隔；空值不写键。
    if "language" in row:
        lang = normalize_language(row.get("language"))
        if lang:
            row["language"] = lang
            stats["language_present"] += 1
        else:
            row.pop("language", None)

    # 7) codec / bitrate 校验。
    codec_before = str(row.get("codec") or "")
    codec_after, action = normalize_codec(codec_before, url)
    if action == "inferred":
        row["codec"] = codec_after
        stats["codec_inferred"] += 1
    elif action == "cleared_unknown":
        row["codec"] = ""
        stats["codec_unknown_cleared"] += 1
    elif codec_after != codec_before:
        row["codec"] = codec_after

    bitrate_before = row.get("bitrate", 0)
    bitrate_after, invalid = normalize_bitrate(bitrate_before)
    if invalid:
        row["bitrate"] = bitrate_after
        stats["bitrate_invalid_zeroed"] += 1
        if len(samples["bitrate_invalid"]) < 12:
            samples["bitrate_invalid"].append({"id": sid, "name": row.get("name", ""), "bitrate": bitrate_before})
    elif row.get("bitrate") != bitrate_after:
        row["bitrate"] = bitrate_after

    after = json.dumps(row, ensure_ascii=False, sort_keys=True, separators=(",", ":"))
    return before != after


def main() -> int:
    ap = argparse.ArgumentParser(description="P1 电台种子数据清洗")
    ap.add_argument("--seed", default=str(DEFAULT_SEED))
    ap.add_argument("--taxonomy", default=str(DEFAULT_TAXONOMY))
    ap.add_argument("--report", default=str(DEFAULT_REPORT))
    ap.add_argument("--dry-run", action="store_true")
    ap.add_argument("--no-taxonomy-hash", action="store_true")
    args = ap.parse_args()

    seed_path = pathlib.Path(args.seed).resolve()
    taxonomy_path = pathlib.Path(args.taxonomy).resolve()
    rows = json.loads(seed_path.read_text(encoding="utf-8"))
    if not isinstance(rows, list):
        print("seed must be a JSON array", file=sys.stderr)
        return 1

    stats: dict = collections.Counter()
    stats["rows"] = len(rows)
    stats["homepage_blank_before"] = sum(1 for r in rows if not str(r.get("homepage") or "").strip())
    stats["country_code_before"] = sum(1 for r in rows if str(r.get("country_code") or "").strip())
    stats["language_before"] = sum(1 for r in rows if str(r.get("language") or "").strip())
    stats["homepage_raw_before"] = sum(1 for r in rows if str(r.get("homepage_raw") or "").strip())
    samples: dict = collections.defaultdict(list)
    changed_rows = 0
    for row in rows:
        if clean_row(row, stats, samples):
            changed_rows += 1
    stats["rows_changed"] = changed_rows
    stats["homepage_after"] = sum(1 for r in rows if str(r.get("homepage") or "").strip())
    stats["country_code_after"] = sum(1 for r in rows if str(r.get("country_code") or "").strip())
    stats["language_after"] = sum(1 for r in rows if str(r.get("language") or "").strip())
    stats["homepage_raw_after"] = sum(1 for r in rows if str(r.get("homepage_raw") or "").strip())

    # 清洗后 URL 完全重复的情况（如 RockFM #W），只报告不删除，P2 去重负责。
    by_url = collections.defaultdict(list)
    for row in rows:
        key = str(row.get("url_resolved") or "").strip()
        by_url[key].append(str(row.get("stationuuid") or ""))
    dup_groups = [{"url": u, "ids": ids} for u, ids in by_url.items() if u and len(ids) > 1]
    stats["duplicate_url_groups_after"] = len(dup_groups)
    stats["duplicate_url_rows_after"] = sum(len(g["ids"]) for g in dup_groups)
    samples["duplicate_url_groups"] = dup_groups[:12]

    payload = json.dumps(rows, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    report = {
        "schema": 1,
        "dryRun": bool(args.dry_run),
        "seed": str(seed_path),
        "seedBytes": len(payload),
        "stats": dict(stats),
        "samples": dict(samples),
    }
    if not args.dry_run:
        tmp = seed_path.with_name(seed_path.name + ".tmp")
        tmp.write_bytes(payload)
        tmp.replace(seed_path)
        if not args.no_taxonomy_hash:
            report["taxonomy"] = update_taxonomy_hash(seed_path, taxonomy_path)
        report["seedSha256"] = report.get("taxonomy", {}).get("seed_sha256") if not args.no_taxonomy_hash else None
    report_path = pathlib.Path(args.report)
    report_path.parent.mkdir(parents=True, exist_ok=True)
    report_path.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps({k: v for k, v in report.items() if k != "samples"}, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
