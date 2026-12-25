#!/usr/bin/env python3
"""Merge the 45 missing Year-End Lists index lists into data/year-end-lists.json.

Inputs (working artifacts under out/, produced by the source-library audit):
  out/gap_lists_prep.json       45 normalized lists with initial existing-show matches
  out/gap_apple_cache.json      iTunes Search cache for 397 unmatched names
  out/gap_manual_overrides.json optional {"by_apple_id": {listed: id}, "direct": {listed: {...}}}

Idempotent: lists and shows created by a previous run are tracked in
out/gap_generated_ids.json and rebuilt on every run.

Usage:
    python scripts/add-year-end-gaps.py --dry-run
    python scripts/add-year-end-gaps.py --write
"""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import time
import unicodedata
import urllib.parse
import urllib.request
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DATA = ROOT / "data" / "year-end-lists.json"
PREP = ROOT / "out" / "gap_lists_prep.json"
PREP_EXTRA = ROOT / "out" / "gap_lists_prep_extra.json"
CACHE = ROOT / "out" / "gap_apple_cache.json"
OVERRIDES = ROOT / "out" / "gap_manual_overrides.json"
STATE = ROOT / "out" / "gap_generated_ids.json"


def norm(s: str) -> str:
    s = unicodedata.normalize("NFKC", s or "").lower().replace("&", "and")
    return re.sub(r"[^0-9a-z\u4e00-\u9fff]+", "", s)


def slug_id(name: str, taken: set[str]) -> str:
    base = re.sub(
        r"[^a-z0-9]+", "-", unicodedata.normalize("NFKD", name).encode("ascii", "ignore").decode().lower()
    ).strip("-")
    if not base or len(base) > 48:
        base = "show-" + hashlib.sha1(name.encode("utf-8")).hexdigest()[:10]
    base = base[:48].strip("-") or "show"
    out, n = base, 2
    while out in taken:
        out = f"{base}-{n}"
        n += 1
    taken.add(out)
    return out


_lookup_cache: dict[int, dict] = {}


def lookup_apple(apple_id: int) -> dict:
    if apple_id in _lookup_cache:
        return _lookup_cache[apple_id]
    url = "https://itunes.apple.com/lookup?" + urllib.parse.urlencode({"id": str(apple_id), "country": "us"})
    last = None
    hit = {}
    for attempt in range(3):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": "MyTranscript/0.1"})
            with urllib.request.urlopen(req, timeout=25) as resp:
                results = json.load(resp).get("results", [])
            if results:
                hit = results[0]
            break
        except Exception as exc:  # noqa: BLE001
            last = exc
            time.sleep([3, 8, 15][attempt])
    if not hit and last:
        raise RuntimeError(f"lookup {apple_id} failed: {last}")
    _lookup_cache[apple_id] = hit
    return hit


def show_from_apple(hit: dict, listed: str, note: str) -> dict:
    name = (hit.get("collectionName") or hit.get("trackName") or listed).strip()
    return {
        "name": name,
        "language": "en",
        "aliases": [],
        "feedUrl": hit.get("feedUrl") or "",
        "artwork": hit.get("artworkUrl600") or hit.get("artworkUrl100") or "",
        "author": hit.get("artistName") or "",
        "genre": hit.get("primaryGenreName") or "",
        "episodeCount": hit.get("trackCount") or 0,
        "appleId": hit.get("collectionId"),
        "appleName": hit.get("collectionName") or hit.get("trackName") or "",
        "appleUrl": hit.get("trackViewUrl") or "",
        "resolution": "apple",
        "resolutionNote": note,
    }


def show_unresolved(listed: str) -> dict:
    return {
        "name": listed,
        "language": "en",
        "aliases": [],
        "feedUrl": None,
        "artwork": None,
        "author": None,
        "genre": None,
        "episodeCount": 0,
        "appleId": None,
        "appleName": None,
        "appleUrl": None,
        "resolution": "unresolved",
        "resolutionNote": "unresolved",
    }


def source_type_for(list_id: str, outlet: str, title: str) -> str:
    """榜单类型：editorial / platform_chart / audience_choice / industry_award / genre_selection。"""
    lid = (list_id or "").lower()
    text = f"{outlet} {title}".lower()
    if lid.startswith(("apple-", "spotify-", "harmonyos-")):
        return "platform_chart"
    if lid.startswith(("xiaoyuzhou-", "douban-")):
        return "audience_choice"
    if any(k in text for k in ("award", "ambies", "webby", "signal awards")):
        return "industry_award"
    return "editorial"


def add_alias(show: dict, listed: str) -> None:
    if not listed:
        return
    if norm(listed) == norm(show["name"]):
        return
    if norm(listed) in {norm(a) for a in show.get("aliases", [])}:
        return
    show.setdefault("aliases", []).append(listed)


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--write", action="store_true")
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()
    write = args.write and not args.dry_run

    archive = json.loads(DATA.read_text(encoding="utf-8"))
    prep = json.loads(PREP.read_text(encoding="utf-8"))
    if PREP_EXTRA.exists():
        prep = prep + json.loads(PREP_EXTRA.read_text(encoding="utf-8"))
    cache = json.loads(CACHE.read_text(encoding="utf-8"))
    overrides = json.loads(OVERRIDES.read_text(encoding="utf-8")) if OVERRIDES.exists() else {}
    state = json.loads(STATE.read_text(encoding="utf-8")) if STATE.exists() else {"listIds": [], "showIds": []}
    old_lids, old_sids = set(state.get("listIds", [])), set(state.get("showIds", []))

    base_lists = [l for l in archive["lists"] if l["id"] not in old_lids]
    base_shows = [s for s in archive["shows"] if s["id"] not in old_sids]
    lists_by_id = {l["id"]: l for l in base_lists}
    shows_by_id = {s["id"]: s for s in base_shows}
    taken_show_ids = set(shows_by_id)
    by_apple_id = {s["appleId"]: s for s in base_shows if s.get("appleId")}
    by_norm = {}
    for s in base_shows:
        by_norm.setdefault(norm(s["name"]), s)
        for a in s.get("aliases", []):
            by_norm.setdefault(norm(a), s)

    manual_ids = {norm(k): int(v) for k, v in overrides.get("by_apple_id", {}).items()}
    manual_direct = {norm(k): v for k, v in overrides.get("direct", {}).items()}
    prepped_existing = {norm(e["listed"]): e.get("existingId") for l in prep for e in l["entries"] if e.get("existingId")}

    unresolved: list[str] = []
    new_show_ids: list[str] = []
    matched_stats = {"existing_prep": 0, "existing_by_apple": 0, "existing_by_name": 0, "new_apple": 0,
                     "manual_apple": 0, "manual_direct": 0, "unresolved": 0}
    cache_by_norm = {norm(k): v for k, v in cache.items()}
    resolved_show_for: dict[str, str] = {}

    def lookup_listed(listed: str):
        key = norm(listed)
        if key in resolved_show_for and resolved_show_for[key] in shows_by_id:
            return shows_by_id[resolved_show_for[key]], "existing_prep"
        ex_id = prepped_existing.get(key)
        if ex_id and ex_id in shows_by_id:
            return shows_by_id[ex_id], "existing_prep"
        ex = by_norm.get(key)
        if ex:
            return ex, "existing_by_name"
        if key in manual_direct:
            spec = manual_direct[key]
            name = spec.get("name") or listed
            ex = by_norm.get(norm(name))
            if ex:
                add_alias(ex, listed)
                return ex, "existing_by_name"
            sid = slug_id(name, taken_show_ids)
            apple_id = spec.get("appleId")
            show = {
                "id": sid, "name": name, "language": "en", "aliases": [],
                "feedUrl": spec.get("feedUrl"), "artwork": spec.get("artwork"),
                "author": spec.get("author"), "genre": spec.get("genre"),
                "episodeCount": spec.get("episodeCount") or 0,
                "appleId": apple_id, "appleName": spec.get("appleName") or name,
                "appleUrl": spec.get("appleUrl"),
                "resolution": "manual", "resolutionNote": spec.get("note") or "manual override",
            }
            add_alias(show, listed)
            shows_by_id[sid] = show; new_show_ids.append(sid); by_norm[norm(name)] = show
            if apple_id:
                by_apple_id[apple_id] = show
            return show, "manual_direct"
        apple_id = manual_ids.get(key)
        if apple_id:
            hit = lookup_apple(apple_id)
            if not hit:
                return None, "unresolved"
            apple_id = hit.get("collectionId") or apple_id
            if apple_id in by_apple_id:
                show = by_apple_id[apple_id]
                add_alias(show, listed)
                return show, "existing_by_apple"
            show = show_from_apple(hit, listed, f"manual:{apple_id}")
            sid = slug_id(show["name"], taken_show_ids)
            show = {"id": sid, **show}
            add_alias(show, listed)
            shows_by_id[sid] = show; new_show_ids.append(sid)
            by_norm.setdefault(norm(show["name"]), show)
            for alias in show.get("aliases", []):
                by_norm.setdefault(norm(alias), show)
            by_apple_id[apple_id] = show
            return show, "manual_apple"
        rec = cache_by_norm.get(key)
        if rec and rec.get("reason") == "matched" and rec.get("appleId"):
            apple_id = rec["appleId"]
            if apple_id in by_apple_id:
                show = by_apple_id[apple_id]
                add_alias(show, listed)
                return show, "existing_by_apple"
            show = show_from_apple(
                {"collectionId": apple_id, "collectionName": rec.get("appleName"),
                 "feedUrl": rec.get("feedUrl"), "artworkUrl600": rec.get("artwork"),
                 "artistName": rec.get("author"), "primaryGenreName": rec.get("genre"),
                 "trackCount": rec.get("episodeCount"), "trackViewUrl": rec.get("appleUrl")},
                listed,
                f"{rec.get('country')}:{rec.get('appleName')}:{rec.get('why')}:{rec.get('score')}",
            )
            sid = slug_id(show["name"], taken_show_ids)
            show = {"id": sid, **show}
            add_alias(show, listed)
            shows_by_id[sid] = show; new_show_ids.append(sid)
            by_norm.setdefault(norm(show["name"]), show)
            for alias in show.get("aliases", []):
                by_norm.setdefault(norm(alias), show)
            by_apple_id[apple_id] = show
            return show, "new_apple"
        return None, "unresolved"

    # Resolve every listed name once (dedupe by normalized name).
    all_listed = []
    seen_listed = set()
    for l in prep:
        for e in l["entries"]:
            nk = norm(e["listed"])
            if nk not in seen_listed:
                seen_listed.add(nk)
                all_listed.append(e["listed"])

    for listed in all_listed:
        show, how = lookup_listed(listed)
        matched_stats[how] = matched_stats.get(how, 0) + 1
        if show is None:
            unresolved.append(listed)
            show = show_unresolved(listed)
            sid = slug_id(listed, taken_show_ids)
            show = {"id": sid, **show}
            shows_by_id[sid] = show; new_show_ids.append(sid)
        resolved_show_for[norm(listed)] = show["id"]

    new_lists = []
    for l in prep:
        entries = []
        for i, e in enumerate(l["entries"], 1):
            entries.append({
                "rank": i if l["ranked"] else None,
                "name": e.get("display") or e["listed"],
                "showId": resolved_show_for[norm(e["listed"])],
            })
        new_lists.append({
            "id": l["id"], "outlet": l["outlet"], "year": l["year"], "title": l["title"], "url": l["url"],
            "language": l["language"], "kind": l["kind"],
            "sourceType": l.get("sourceType") or source_type_for(l["id"], l.get("outlet", ""), l.get("title", "")),
            "completeness": l["completeness"],
            "coverage": {"collected": len(entries), "total": l.get("total") or len(entries)},
            "note": l.get("note") or "",
            "sections": [{"name": "overall", "title": "", "ranked": bool(l["ranked"]), "entries": entries}],
        })

    # Order: year descending; existing lists preserve their relative order; new lists appended per year in prep order.
    existing_order = {}
    for idx, l in enumerate(base_lists):
        existing_order.setdefault(l["year"], []).append((idx, l))
    new_by_year: dict[int, list] = {}
    for l in new_lists:
        new_by_year.setdefault(l["year"], []).append(l)
    years = sorted({l["year"] for l in base_lists} | set(new_by_year), reverse=True)
    merged_lists = []
    for y in years:
        merged_lists.extend([l for _, l in sorted(existing_order.get(y, []), key=lambda x: x[0])])
        merged_lists.extend(new_by_year.get(y, []))
    for l in merged_lists:
        l.setdefault("sourceType", source_type_for(l.get("id", ""), l.get("outlet", ""), l.get("title", "")))

    all_shows = list(base_shows) + [shows_by_id[sid] for sid in new_show_ids]
    archive["generatedAt"] = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    archive["lists"] = merged_lists
    archive["shows"] = all_shows

    # Validate
    lid_set = set()
    for l in merged_lists:
        assert l["id"] not in lid_set, f"duplicate list id {l['id']}"
        lid_set.add(l["id"])
        for sec in l["sections"]:
            for e in sec["entries"]:
                assert e["showId"] in shows_by_id, f"missing show {e['showId']}"
    sid_set = set()
    for s in all_shows:
        assert s["id"] not in sid_set, f"duplicate show id {s['id']}"
        sid_set.add(s["id"])

    entries_total = sum(len(sec["entries"]) for l in merged_lists for sec in l["sections"])
    by_year: dict[int, int] = {}
    for l in merged_lists:
        by_year[l["year"]] = by_year.get(l["year"], 0) + 1

    print("new lists", len(new_lists), "new entries", sum(len(l['sections'][0]['entries']) for l in new_lists))
    print("total lists", len(merged_lists), "total entries", entries_total, "total shows", len(all_shows))
    print("lists by year", dict(sorted(by_year.items(), reverse=True)))
    print("resolution stats", matched_stats)
    print("unresolved unique", len(unresolved), "of", len(all_listed))
    for u in unresolved:
        print("  UNRESOLVED:", u)
    new_shows = [shows_by_id[sid] for sid in new_show_ids]
    print("new shows", len(new_shows), "apple", sum(1 for s in new_shows if s["resolution"] == "apple"),
          "manual", sum(1 for s in new_shows if s["resolution"] == "manual"),
          "unresolved", sum(1 for s in new_shows if s["resolution"] == "unresolved"))
    print("new shows without artwork", sum(1 for s in new_shows if not s.get("artwork")))

    if write:
        DATA.write_text(json.dumps(archive, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        STATE.write_text(json.dumps({
            "listIds": [l["id"] for l in new_lists],
            "showIds": new_show_ids,
        }, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
        print("written", DATA)
    else:
        print("DRY RUN, nothing written")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())