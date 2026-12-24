#!/usr/bin/env python3
"""Build the runtime year-end podcast archive snapshot and resolve Apple feed metadata."""
import concurrent.futures
import hashlib
import json
import re
import time
import unicodedata
import urllib.error
import urllib.parse
import urllib.request
import os
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SRC = Path(os.environ.get("MYT_YEAR_END_SRC", ROOT / "核心榜单清洗结果.json"))
OUT = Path(os.environ.get("MYT_YEAR_END_OUT", ROOT / "data" / "year-end-lists.json"))
CACHE = Path(os.environ.get("MYT_YEAR_END_CACHE", ROOT / "year_end_apple_cache.json"))

# Known completeness gaps from the source audit.
PARTIAL = {
    "bbc-2025-midyear": (3, 10),
}
ALPHA_LISTS = {"paste-2022"}

# Corrections for names that the original list used with a subtitle/season or an alias.
MANUAL = {
    "In The Dark (Season 3)": ("In The Dark", "us"),
    "99% Invisible: The Power Broker": ("99% Invisible", "us"),
    "99% Invisible's Breakdown Of 'The Power Broker'": ("99% Invisible", "us", "99% Invisible"),
    "The Plot Thickens: Season 6": ("The Plot Thickens", "us"),
    "McCartney: A Life in Lyrics": ("McCartney: A Life in Lyrics", "us"),
    "On the Media: The Harvard Plan, Season 2": ("On the Media", "us"),
    "The Powers That Be (Daily)": ("The Powers That Be", "us"),
    "Sixteenth Minute (Of Fame)": ("Sixteenth Minute", "us"),
    "Nashville Now": ("Rolling Stone Nashville Now", "us", "Rolling Stone Nashville Now"),
    "Critics at Large": ("Critics at Large | The New Yorker", "us", "Critics at Large | The New Yorker"),
    "Ill-Advised with Bill Nighy": ("ill-advised by Bill Nighy", "us", "ill-advised by Bill Nighy"),
    "Betwixt The Sheets": ("Betwixt The Sheets: The History of Sex, Scandal & Society", "us", "Betwixt The Sheets: The History of Sex, Scandal & Society"),
    "Wiser Than Me": ("Wiser Than Me with Julia Louis-Dreyfus", "us", "Wiser Than Me with Julia Louis-Dreyfus"),
    "Into It": ("Into It: A Vulture Podcast with Sam Sanders", "us", "Into It: A Vulture Podcast with Sam Sanders"),
    "洪晃播客自传 | 歪打正着": ("洪晃播客｜歪打正着", "cn", "洪晃播客｜歪打正着"),
    "逃班威龙": ("逃班｜Talking Band", "cn", "逃班｜Talking Band"),
}


def norm(s: str) -> str:
    s = unicodedata.normalize("NFKC", s).lower()
    s = s.replace("&", "and")
    return re.sub(r"[^0-9a-z\u4e00-\u9fff]+", "", s)


def query_variants(name: str) -> list[str]:
    out = [name]
    base = re.sub(r"\s*[（(][^）)]*(?:season|第[^）)]*季)[^）)]*[）)]", "", name, flags=re.I).strip()
    if base != name:
        out.append(base)
    for sep in [" | ", "｜", "：", ":", " - ", " – "]:
        if sep in name:
            head = name.split(sep, 1)[0].strip()
            if len(norm(head)) >= 2:
                out.append(head)
            break
    # Keep order, drop duplicates.
    return list(dict.fromkeys([v for v in out if v.strip()]))


def pick(results: list[dict], name: str, accept: str | None = None) -> tuple[dict | None, str]:
    if not results:
        return None, "no_results"
    candidates = [name] + ([accept] if accept else [])
    targets = {norm(x) for x in candidates}
    bases = []
    for c in candidates:
        for v in query_variants(c):
            nv = norm(v)
            if nv not in bases:
                bases.append(nv)
    best = None
    best_score = 0
    best_reason = "no_match"
    for idx, r in enumerate(results):
        cn = r.get("collectionName") or r.get("trackName") or ""
        if not cn or not r.get("feedUrl"):
            continue
        n = norm(cn)
        score = 0
        reason = ""
        if n in targets:
            score, reason = 100, "exact"
        elif n in bases:
            score, reason = 94, "base"
        else:
            for b in bases:
                if len(b) >= 4 and (n.startswith(b) or b.startswith(n)):
                    # Prefer near-equal length; reject very short prefix matches.
                    ratio = min(len(n), len(b)) / max(len(n), len(b))
                    if ratio >= 0.65:
                        score, reason = 84 + int(ratio * 8), "prefix"
                        break
        if score > best_score:
            best, best_score, best_reason = r, score, reason
        elif score == best_score and score and best is not None:
            # keep earlier (Apple relevance)
            pass
    if best is not None and best_score >= 88:
        return best, f"{best_reason}:{best_score}"
    return None, f"low_score:{best_score}" if best is not None else "no_match"


def fetch(term: str, country: str) -> list[dict]:
    url = "https://itunes.apple.com/search?" + urllib.parse.urlencode(
        {"media": "podcast", "entity": "podcast", "limit": "8", "term": term, "country": country}
    )
    last: Exception | None = None
    for attempt in range(4):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": "MyTranscript/0.1"})
            with urllib.request.urlopen(req, timeout=25) as resp:
                return json.load(resp).get("results", [])
        except urllib.error.HTTPError as exc:
            last = exc
            if exc.code in (403, 429):
                time.sleep([4, 10, 25, 45][attempt])
                continue
            raise
        except Exception as exc:
            last = exc
            time.sleep(2 * (attempt + 1))
    raise last or RuntimeError("request failed")


def resolve(name: str, language: str, cache: dict) -> dict:
    key = f"{language}|{name}"
    if key in cache:
        return cache[key]
    countries = ["cn", "us"] if language == "zh" else ["us", "gb"]
    manual = MANUAL.get(name)
    if manual:
        countries = [manual[1]]
    attempts = []
    chosen = None
    reason = "unresolved"
    saw_ok = False
    for term in ([manual[0]] if manual else query_variants(name)):
        for country in countries:
            attempts.append((term, country))
            try:
                results = fetch(term, country)
                saw_ok = True
            except Exception as e:
                attempts.append((term, country, f"ERR:{e}"))
                time.sleep(1.5)
                continue
            hit, why = pick(results, name, manual[2] if manual and len(manual) > 2 else None)
            if hit is not None:
                chosen = hit
                reason = f"{country}:{term}:{why}"
                break
        if chosen is not None:
            break
    if chosen is None and not saw_ok:
        # Every request failed at the network/rate-limit layer: leave uncached so a later run retries.
        return {"reason": "error", "attempts": attempts}
    rec = {"reason": reason, "attempts": attempts}
    if chosen is not None:
        rec.update(
            {
                "appleName": chosen.get("collectionName") or chosen.get("trackName") or "",
                "appleId": chosen.get("collectionId"),
                "feedUrl": chosen.get("feedUrl") or "",
                "artwork": chosen.get("artworkUrl600") or chosen.get("artworkUrl100") or "",
                "author": chosen.get("artistName") or "",
                "genre": chosen.get("primaryGenreName") or "",
                "episodeCount": chosen.get("trackCount") or 0,
                "appleUrl": chosen.get("trackViewUrl") or "",
            }
        )
    cache[key] = rec
    return rec


def slug_id(name: str, taken: set[str]) -> str:
    # Stable ASCII id; readable for Latin names, short hash for everything else.
    base = re.sub(r"[^a-z0-9]+", "-", unicodedata.normalize("NFKD", name).encode("ascii", "ignore").decode().lower()).strip("-")
    if not base or len(base) > 48:
        base = "show-" + hashlib.sha1(name.encode("utf-8")).hexdigest()[:10]
    base = base[:48].strip("-") or "show"
    out, n = base, 2
    while out in taken:
        out = f"{base}-{n}"
        n += 1
    taken.add(out)
    return out


def main():
    d = json.loads(SRC.read_text(encoding="utf-8"))
    cache = json.loads(CACHE.read_text(encoding="utf-8")) if CACHE.exists() else {}
    podcasts = d["podcasts"]
    todo = [p for p in podcasts if f"{p['language']}|{p['podcast']}" not in cache]
    print(f"resolving {len(todo)}/{len(podcasts)} (cached {len(cache)})")
    done = 0
    with concurrent.futures.ThreadPoolExecutor(max_workers=4) as ex:
        futs = {ex.submit(resolve, p["podcast"], p["language"], cache): p for p in todo}
        for fut in concurrent.futures.as_completed(futs):
            fut.result()
            done += 1
            if done % 25 == 0:
                CACHE.write_text(json.dumps(cache, ensure_ascii=False, indent=2), encoding="utf-8")
                print(f"  {done}/{len(todo)}", flush=True)
    CACHE.write_text(json.dumps(cache, ensure_ascii=False, indent=2), encoding="utf-8")

    # Show ids and normalized show table.
    taken: set[str] = set()
    show_id = {}
    shows = []
    resolved = 0
    for p in podcasts:
        name = p["podcast"]
        sid = slug_id(name, taken)
        show_id[name] = sid
        r = cache.get(f"{p['language']}|{name}", {"reason": "error"})
        ok = bool(r.get("feedUrl", "").startswith("http"))
        resolved += int(ok)
        shows.append(
            {
                "id": sid,
                "name": name,
                "language": p["language"],
                "aliases": [],
                "feedUrl": r.get("feedUrl") or None,
                "artwork": r.get("artwork") or None,
                "author": r.get("author") or None,
                "genre": r.get("genre") or None,
                "episodeCount": r.get("episodeCount") or 0,
                "appleId": r.get("appleId"),
                "appleName": r.get("appleName") or None,
                "appleUrl": r.get("appleUrl") or None,
                "resolution": "apple" if ok else "unresolved",
                "resolutionNote": r.get("reason") or "",
            }
        )

    # Lists in source-file (year desc) order.
    mentions = d["mentions"]
    by_list: dict[str, list[dict]] = {}
    for m in mentions:
        by_list.setdefault(m["source_id"], []).append(m)
    order = list(dict.fromkeys(m["source_id"] for m in mentions))
    lists = []
    for sid in order:
        ms = by_list[sid]
        first = ms[0]
        sections: dict[str, list[dict]] = {}
        for m in ms:
            sections.setdefault(m["section"] or "overall", []).append(m)
        sec_out = []
        for sec, sms in sections.items():
            entries = []
            for m in sms:
                entries.append(
                    {
                        "rank": m.get("rank"),
                        "name": m.get("name_as_listed") or m["podcast"],
                        "showId": show_id[m["podcast"]],
                    }
                )
            sec_out.append(
                {
                    "name": sec,
                    "title": "" if sec == "overall" else sec,
                    "ranked": bool(first.get("ranked_list")) and all(e["rank"] is not None for e in entries),
                    "entries": entries,
                }
            )
        coll, total = PARTIAL.get(sid, (len(ms), len(ms)))
        kind = "alphabetical" if sid in ALPHA_LISTS else ("ranked" if first.get("ranked_list") else "unranked")
        note = ""
        if sid in PARTIAL:
            note = "原榜完整；本站仅收录其中 {} 条公开摘要".format(len(ms))
        elif sid in ALPHA_LISTS:
            note = "原榜按字母序排列，无排名"
        lists.append(
            {
                "id": sid,
                "outlet": first["source"],
                "year": first["year"],
                "title": first["list_title"],
                "url": first["source_url"],
                "language": first["language"],
                "kind": kind,
                "completeness": first.get("extraction_status") or "complete",
                "coverage": {"collected": coll, "total": total},
                "note": note,
                "sections": sec_out,
            }
        )

    # Sort lists: year newest first, then original source order.
    lists.sort(key=lambda l: (-int(l["year"]), order.index(l["id"])))

    out = {
        "schemaVersion": 1,
        "generatedAt": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "lists": lists,
        "shows": shows,
    }
    OUT.write_text(json.dumps(out, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"wrote {OUT}: {len(lists)} lists, {len(shows)} shows, resolved={resolved}, unresolved={len(shows)-resolved}")

    unresolved = [s for s in shows if s["resolution"] == "unresolved"]
    print("unresolved:")
    for s in unresolved:
        print(f"  [{s['language']}] {s['name']}  ({s['resolutionNote']})")


if __name__ == "__main__":
    main()