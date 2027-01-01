#!/usr/bin/env python3
"""Complete the remaining 2026 year-end award and audience-metric lists.

Idempotent by list id. Expands three partial award lists to the official
category totals and adds verifiable Edison / Podtrac back issues:

- Ambies 2026: 20/31 -> 32/32 official categories (32 categories, not 31).
- Signal Awards 2026: 35/161 -> 161/161 Genre Gold winner records.
- Webby Awards 2026: 31/63 -> 63/63 Podcasts Webby Winner records.
- Edison Podcast Metrics: add Q1 2026, Q2 2026 and Q4 2025 Top 50.
- Podtrac: add September and October 2026 Top 20 (republished in full by RADIO ONLINE).

Show profiles are reused by normalized title/alias. Missing show profiles are
resolved through the same iTunes lookup cache as add-year-end-2026-metrics.py.
"""
from __future__ import annotations

import argparse
import concurrent.futures
import importlib.util
import json
import re
import sys
import urllib.request
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "data" / "year-end-lists.json"
CACHE = ROOT / "year_end_apple_cache.json"
BASE_SCRIPT = ROOT / "scripts" / "add-year-end-2026-metrics.py"


def load_base():
    spec = importlib.util.spec_from_file_location("ye_base", BASE_SCRIPT)
    assert spec and spec.loader
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


BASE = load_base()
norm = BASE.norm

SIGNAL_API = "https://api.recogmedia.net/api/winners/GetWinners/"
SIGNAL_PAGE = "https://www.signalaward.com/winners/?season=2026"
SIGNAL_PAYLOAD = {
    "PropertyID": "15",
    "PageNumber": 1,
    "PageCount": 2000,
    "AwardOptionID": None,
    "SearchText": None,
    "SortBy": "7",
    "CategoryTypeIds": [],
    "YearOptionID": 1102,
    "MediaTypeOptionID": 1979,
}

WEBBY_SEARCH_API = "https://api.recogmedia.net/api/search/search"
WEBBY_PAGE = "https://winners.webbyawards.com/winners/2026/podcasts"

EDISON_Q1_2026_URL = "https://ssrs.com/news/the-top-50-podcasts-in-the-u-s-q1-2026/"
EDISON_Q2_2026_URL = "https://ssrs.com/news/the-top-50-podcasts-in-the-u-s-q2-2026/"
EDISON_Q4_2025_URL = "https://ssrs.com/news/the-top-50-podcasts-in-the-u-s-for-q4-2025/"
PODTRAC_SEP_URL = "https://news.radio-online.com/articles/n49514/Podtrac-Releases-September-2026-Podcast-Rankings"
PODTRAC_OCT_URL = "https://news.radio-online.com/cgi-bin/rol.exe/headline_id=n49639"

# The 12 Ambies categories that were previously excluded. Values are
# (category, listed title, associated show profile key).
AMBIES_EXTRA = [
    ("Best Ad Read", "Conan O'Brien Needs a Friend", "Conan O'Brien Needs a Friend"),
    ("Best Indie Podcast Host or Hosts", "Jamie Feldman & Rachel Webster (Debt Heads)", "Debt Heads"),
    ("Best Original Score and Music Supervision", "Sam Ewing & Marcus Bagala — DC High Volume: Batman", "DC High Volume: Batman"),
    ("Best Performance in Audio Fiction", "Maulik Pancholy, Murray Bartlett, et al. — Murder at the Patel Motel", "Murder at the Patel Motel"),
    ("Best Podcast Host or Hosts", "Rachel Martin — Wild Card with Rachel Martin", "Wild Card with Rachel Martin"),
    ("Best Production and Sound Design", "Alex Vespestad, Steven Perez, et al. — Wisecrack", "Wisecrack"),
    ("Best Reporting", "Robyn Semien — Question Everything", "Question Everything"),
    ("Best Scriptwriting, Fiction", "Jana Naomi Smith — Red for Revolution", "Red for Revolution"),
    ("Best Scriptwriting, Non-Fiction", "Charles Forbes and Edd Hedges — Wisecrack", "Wisecrack"),
    ("Best Spanish Language Narrative Podcast - Fiction or Non-Fiction", "No Me Provoquen", "No Me Provoquen"),
    ("Best Use of Video in a Podcast", "Tales Unrolled", "Tales Unrolled"),
    ("Podcast Advertiser Innovator Award", "Charlie's Place", "Charlie's Place"),
]

# Webby Features winners that are episode/score works rather than a show
# profile; these remain read-only entries with no showId.
WEBBY_UNLINKED = {
    "Michelle Obama Reveals All: Life-Changing Lessons on Fear, Faith & Hope - The Jamie Kern Lima Show",
    "Kacey Musgraves & Paul Stamets on The Magic of Mushrooms",
    "Full Body Chills Score",
}

EDISON_Q1_2026 = [
    "The Joe Rogan Experience", "Crime Junkie", "The Daily", "Call Her Daddy", "SmartLess",
    "Stuff You Should Know", "Dateline NBC", "This Past Weekend with Theo Von",
    "MrBallen Podcast: Strange, Dark & Mysterious Stories", "New Heights with Jason & Travis Kelce",
    "The Breakfast Club", "Pod Save America", "Good Hang with Amy Poehler", "The MeidasTouch Podcast",
    "Conan O'Brien Needs a Friend", "The Mel Robbins Podcast", "TED Talks Daily", "Planet Money",
    "The Megyn Kelly Show", "Rotten Mango", "Morbid", "This American Life", "Bad Friends",
    "The Ben Shapiro Show", "Huberman Lab", "The Diary of a CEO with Steven Bartlett",
    "The Ramsey Show", "48 Hours", "The Tucker Carlson Show",
    "My Favorite Murder with Karen Kilgariff and Georgia Hardstark", "KILL TONY", "Freakonomics Radio",
    "Club Shay Shay", "Candace", "Drink Champs", "Up First from NPR", "The Herd with Colin Cowherd",
    "Armchair Expert with Dax Shepard", "The Basement Yard", "You Should Know Podcast",
    "Pardon My Take", "The Bill Simmons Podcast", "The Dan Bongino Show",
    "Wait Wait... Don't Tell Me!", "Fresh Air", "Million Dollaz Worth Of Game", "Distractible",
    "Nightcap", "Dumb Blonde", "Giggly Squad",
]
assert len(EDISON_Q1_2026) == 50, len(EDISON_Q1_2026)

EDISON_Q2_2026 = [
    "The Joe Rogan Experience", "Crime Junkie", "The Daily", "Call Her Daddy", "SmartLess",
    "Dateline NBC", "New Heights with Jason & Travis Kelce", "This Past Weekend w/ Theo Von",
    "Stuff You Should Know", "MrBallen Podcast: Strange, Dark & Mysterious Stories",
    "The Breakfast Club", "The MeidasTouch Podcast", "Rotten Mango", "Pod Save America", "Morbid",
    "Bad Friends", "This American Life", "Planet Money", "Conan O'Brien Needs a Friend",
    "The Diary Of A CEO with Steven Bartlett", "Good Hang with Amy Poehler", "Huberman Lab",
    "Club Shay Shay", "48 Hours", "The Bill Simmons Podcast", "Murder, Mystery & Makeup",
    "The Mel Robbins Podcast", "Radiolab", "Serial", "Candace", "TED Talks Daily",
    "Pardon My Take", "KILL TONY", "The Ben Shapiro Show", "Wait Wait... Don't Tell Me!",
    "The Tucker Carlson Show", "My Favorite Murder with Karen Kilgariff and Georgia Hardstark",
    "The Pat McAfee Show", "The Rest is History", "The Shawn Ryan Show", "The Ramsey Show",
    "Lex Fridman Podcast", "The Joe Budden Podcast", "The Megyn Kelly Show", "Up First from NPR",
    "The Why Files: Operation Podcast", "The Bulwark Podcast", "Not Gonna Lie with Kylie Kelce",
    "Dumb Blonde", "How I Built This with Guy Raz",
]

EDISON_Q4_2025 = [
    "The Joe Rogan Experience", "Crime Junkie", "The Daily", "Call Her Daddy", "SmartLess",
    "Stuff You Should Know", "This American Life", "This Past Weekend w/ Theo Von", "Dateline NBC",
    "New Heights with Jason & Travis Kelce", "Morbid", "Bad Friends", "The Megyn Kelly Show",
    "Rotten Mango", "The Breakfast Club", "Radiolab",
    "MrBallen Podcast: Strange, Dark & Mysterious Stories", "The MeidasTouch Podcast",
    "The Mel Robbins Podcast", "The Tucker Carlson Show", "Million Dollaz Worth Of Game",
    "TED Talks Daily", "My Favorite Murder with Karen Kilgariff and Georgia Hardstark",
    "Pod Save America", "Club Shay Shay", "Conan O'Brien Needs a Friend", "Dumb Blonde",
    "Planet Money", "Not Gonna Lie with Kylie Kelce", "Impaulsive with Logan Paul",
    "Murder, Mystery & Makeup", "The Basement Yard", "The Moth",
    "The Diary Of A CEO with Steven Bartlett", "Candace", "No Jumper", "Up First from NPR",
    "Good Hang with Amy Poehler", "The Shawn Ryan Show", "The Pat McAfee Show", "Distractible",
    "Pardon My Take", "The Joe Budden Podcast", "Huberman Lab", "The 85 South Show",
    "How I Built This with Guy Raz", "The Charlie Kirk Show", "The Ben Shapiro Show",
    "The Bill Simmons Podcast", "Armchair Expert with Dax Shepard",
]
assert len(EDISON_Q2_2026) == 50, len(EDISON_Q2_2026)
assert len(EDISON_Q4_2025) == 50, len(EDISON_Q4_2025)

PODTRAC_SEP_2026 = [
    "Crime Junkie", "The Daily", "NPR News Now", "Up First from NPR", "Dateline NBC",
    "Fox News Hourly Update", "Pardon My Take", "Pod Save America", "The Ben Shapiro Show",
    "This American Life", "Stuff You Should Know", "48 Hours", "The Shawn Ryan Show",
    "The Dan Bongino Show", "My Favorite Murder with Karen Kilgariff and Georgia Hardstark",
    "The Ezra Klein Show", "20/20", "Today, Explained", "Morning Wire", "The Tim Dillon Show",
]
PODTRAC_OCT_2026 = [
    "Crime Junkie", "The Daily", "NPR News Now", "Up First from NPR", "Dateline NBC",
    "Pod Save America", "Fox News Hourly Update", "Pardon My Take", "The Ben Shapiro Show",
    "Stuff You Should Know", "This American Life", "The Ezra Klein Show", "The Shawn Ryan Show",
    "The Dan Bongino Show", "48 Hours", "My Favorite Murder with Karen Kilgariff and Georgia Hardstark",
    "Today, Explained", "The Tim Dillon Show", "20/20", "Morning Wire",
]
assert len(PODTRAC_SEP_2026) == 20
assert len(PODTRAC_OCT_2026) == 20


def post_json(url: str, payload: dict, *, unwrap_data: bool = False) -> dict:
    body = {"data": payload} if unwrap_data else payload
    req = urllib.request.Request(
        url,
        data=json.dumps(body).encode("utf-8"),
        headers={"Content-Type": "application/json", "User-Agent": "Mozilla/5.0"},
        method="POST",
    )
    with urllib.request.urlopen(req, timeout=90) as resp:
        return json.load(resp)


def fetch_signal_rows() -> list[dict]:
    body = post_json(SIGNAL_API, SIGNAL_PAYLOAD, unwrap_data=True)
    rows = [r for r in (body.get("Data") or []) if r.get("Award") == "Gold" and r.get("CategoryType") == "Genre"]
    assert len(rows) == 161, len(rows)
    return rows


def signal_category_label(cat: str) -> str:
    return cat.split("-", 1)[1] if cat.startswith("Genre-") else cat


def fetch_webby_wins() -> list[tuple[str, str, str]]:
    rows: list[dict] = []
    for page in range(1, 30):
        body = post_json(WEBBY_SEARCH_API, {
            "PageNumber": page, "PieceType": True, "awards": [], "categories": [],
            "years": [2026], "Sort": None, "MediaType": [4], "ByEntries": True,
        })
        data = body.get("Data") or []
        if not data:
            break
        rows.extend(data)
    wins: list[tuple[str, str, str]] = []
    for r in rows:
        for c in r.get("Categories") or []:
            if c.get("IsWinner"):
                wins.append((r["Title"].strip(), c["CategoryType"], c["Category"]))
    assert len(wins) == 63, len(wins)
    return wins


def entry(rank: int | None, name: str, show_id: str) -> dict:
    return {"rank": rank, "name": name, "showId": show_id}


def solve_shows(data: dict, needed: dict[str, list[str]], cache: dict) -> dict[str, str]:
    """Return key -> showId, resolving missing keys into data['shows']."""
    shows = {s["id"]: s for s in data["shows"]}
    by_norm: dict[str, dict] = {}
    for s in shows.values():
        by_norm.setdefault(norm(s["name"]), s)
        for a in s.get("aliases") or []:
            by_norm.setdefault(norm(a), s)

    show_ids: dict[str, str] = {}
    pending: list[tuple[str, list[str]]] = []
    existing_for_key: dict[str, dict] = {}
    for key, names in needed.items():
        existing = None
        for n in [key] + names:
            existing = by_norm.get(norm(n))
            if existing:
                break
        if existing:
            show_ids[key] = existing["id"]
        else:
            pending.append((key, names))

    print(f"resolving {len(pending)} new show profiles (cache {len(cache)})...")
    taken = set(shows.keys()) | {s["id"] for s in data["shows"]}
    new_shows: list[dict] = []
    with concurrent.futures.ThreadPoolExecutor(max_workers=4) as ex:
        futs = {ex.submit(BASE.resolve_show, key, names, cache): key for key, names in pending}
        for fut in concurrent.futures.as_completed(futs):
            key = futs[fut]
            rec = fut.result()
            existing = existing_for_key.get(key)
            sid = existing["id"] if existing else BASE.slug_id(key, taken)
            show_ids[key] = sid
            aliases = list((existing or {}).get("aliases", []))
            for n in names:
                if n and n != key and n not in aliases:
                    aliases.append(n)
            ok = (rec.get("feedUrl") or "").startswith(("http://", "https://"))
            record = {
                "id": sid,
                "name": key,
                "language": (existing or {}).get("language", "en"),
                "aliases": aliases,
                "feedUrl": rec.get("feedUrl") or None,
                "artwork": rec.get("artwork") or None,
                "author": rec.get("author") or None,
                "genre": rec.get("genre") or None,
                "episodeCount": rec.get("episodeCount") or 0,
                "appleId": rec.get("appleId"),
                "appleName": rec.get("appleName") or None,
                "appleUrl": rec.get("appleUrl") or None,
                "resolution": "apple" if (ok or rec.get("appleId")) else "unresolved",
                "resolutionNote": rec.get("resolutionNote") or "",
            }
            if existing:
                shows[sid].update(record)
            else:
                new_shows.append(record)
            print(f"  {key}: {record['resolution']} | {rec.get('appleName') or '-'} | {'feed' if ok else 'NO FEED'}")

    # Preserve newly added aliases on matched existing shows as well.
    for key, names in needed.items():
        sid = show_ids[key]
        s = shows.get(sid)
        if not s:
            continue
        aliases = list(s.get("aliases") or [])
        for n in names:
            if n and n != s["name"] and n not in aliases:
                aliases.append(n)
        if aliases:
            s["aliases"] = aliases

    data["shows"] = list(shows.values()) + sorted(new_shows, key=lambda s: s["name"].lower())
    return show_ids


def ordered_insert(old_lists: list[dict], new_lists: list[dict], replaced_ids: set[str]) -> list[dict]:
    # Lists mutated in place (Ambies/Signal/Webby) stay in place; only de-duplicate ids that are newly added.
    old = [l for l in old_lists if l.get("id") not in {n["id"] for n in new_lists}]
    by_year: dict[int, list[dict]] = {}
    for l in new_lists:
        by_year.setdefault(l["year"], []).append(l)
    result: list[dict] = []
    inserted: set[int] = set()
    for l in old:
        yr = l.get("year")
        if yr in by_year and yr not in inserted:
            result.extend(by_year[yr])
            inserted.add(yr)
        result.append(l)
    for yr, items in by_year.items():
        if yr not in inserted:
            result.extend(items)
    return result


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()

    data = json.loads(OUT.read_text(encoding="utf-8"))
    cache = json.loads(CACHE.read_text(encoding="utf-8")) if CACHE.exists() else {}
    by_id = {l["id"]: l for l in data["lists"]}
    show_by_norm: dict[str, dict] = {}
    for s in data["shows"]:
        show_by_norm.setdefault(norm(s["name"]), s)
        for a in s.get("aliases") or []:
            show_by_norm.setdefault(norm(a), s)

    signal_rows = fetch_signal_rows()
    webby_wins = fetch_webby_wins()

    # ---- collect all show keys that need linking ----
    needed: dict[str, list[str]] = {}
    def need(key: str, listed: str):
        if not key:
            return
        needed.setdefault(key, [])
        if listed and listed not in needed[key]:
            needed[key].append(listed)

    ambies_extra_keys = []
    for cat, listed, key in AMBIES_EXTRA:
        need(key, listed)
        ambies_extra_keys.append(key)

    existing_signal = by_id["signal-2026"]["sections"][0]["entries"]
    existing_signal_names = {norm(e["name"]) for e in existing_signal}
    signal_new_rows = []
    for r in signal_rows:
        title = r["Title"].strip()
        full = f"{signal_category_label(r['Category'])} · {title}"
        if norm(full) in existing_signal_names:
            continue
        need(title, title)
        signal_new_rows.append(r)
    assert len(existing_signal) + len(signal_new_rows) == 161, (len(existing_signal), len(signal_new_rows), signal_new_rows[:2])

    existing_webby = by_id["webby-2026"]["sections"][0]["entries"]
    webby_new_rows = [w for w in webby_wins if w[1] in ("Features", "Individual Episode")]
    amby_webby_titles = {(w[0], w[1], w[2]) for w in webby_new_rows}
    assert len(webby_new_rows) == 32 and len(existing_webby) + len(webby_new_rows) == 63
    for title, ctype, cat in webby_new_rows:
        if ctype == "Individual Episode" or title in WEBBY_UNLINKED:
            continue
        need(title, title)

    edison_lists = [
        ("edison-top50-2026-q2", 2026, "Top 50 Podcasts in the U.S. — Q2 2026", EDISON_Q2_2026_URL,
         EDISON_Q2_2026, "Edison Podcast Metrics 2026 年 Q2 美国 Top 50；基于 5,006 名 13 岁以上每周播客消费者的调查，按受众覆盖率排名，非下载量或单一平台榜。"),
        ("edison-top50-2026-q1", 2026, "Top 50 Podcasts in the U.S. — Q1 2026", EDISON_Q1_2026_URL,
         EDISON_Q1_2026, "Edison Podcast Metrics 2026 年 Q1 美国 Top 50；基于 5,163 名 13 岁以上每周播客消费者的调查，按受众覆盖率排名，非下载量或单一平台榜。"),
        ("edison-top50-2025-q4", 2025, "Top 50 Podcasts in the U.S. — Q4 2025", EDISON_Q4_2025_URL,
         EDISON_Q4_2025, "Edison Podcast Metrics 2025 年 Q4 美国 Top 50；基于 5,044 名 13 岁以上每周播客消费者的调查，按受众覆盖率排名，非下载量或单一平台榜。"),
    ]
    podtrac_lists = [
        ("podtrac-us-2026-10", 2026, "Top U.S. Podcasts — October 2026", PODTRAC_OCT_URL,
         PODTRAC_OCT_2026, "Podtrac 2026 年 10 月美国月度独立受众规模 Top 20；仅统计完整参与 Podtrac 测量的节目，不覆盖所有播客。RADIO ONLINE 全文转载了 Podtrac 官方榜单（Podtrac 官网仅保留当月榜）。"),
        ("podtrac-us-2026-09", 2026, "Top U.S. Podcasts — September 2026", PODTRAC_SEP_URL,
         PODTRAC_SEP_2026, "Podtrac 2026 年 9 月美国月度独立受众规模 Top 20；仅统计完整参与 Podtrac 测量的节目，不覆盖所有播客。RADIO ONLINE 全文转载了 Podtrac 官方榜单（Podtrac 官网仅保留当月榜）。"),
    ]
    for _, _, _, _, names, _ in edison_lists + podtrac_lists:
        for n in names:
            need(n, n)

    show_ids = solve_shows(data, needed, cache)
    print(f"needed keys={len(needed)} unresolved-feed=" + str(sum(1 for k in needed if not show_ids.get(k))))

    new_lists: list[dict] = []
    replaced: set[str] = set()

    # ---- Ambies 2026: 32/32 ----
    l = by_id["ambies-2026"]
    sec = l["sections"][0]
    existing_names = {e["name"] for e in sec["entries"]}
    for cat, listed, key in AMBIES_EXTRA:
        name = f"{cat} · {listed}"
        if name not in existing_names:
            sec["entries"].append(entry(None, name, show_ids[key]))
            existing_names.add(name)
    l["coverage"] = {"collected": len(sec["entries"]), "total": 32}
    l["completeness"] = "complete"
    l["note"] = "The Ambies 共 32 个奖项类别；收录全部 32 项获奖记录（20 项节目类奖项 + 12 项主持、表演、编剧、制作、广告朗读与视频/西语等类别）。非节目类条目以关联节目建链，获奖人名与奖项类别写在条目标题中。"
    assert len(sec["entries"]) == 32, len(sec["entries"])
    replaced.add("ambies-2026")

    # ---- Signal Awards 2026: 161/161 Genre Gold records ----
    l = by_id["signal-2026"]
    sec = l["sections"][0]
    for r in signal_new_rows:
        title = r["Title"].strip()
        name = f"{signal_category_label(r['Category'])} · {title}"
        sec["entries"].append(entry(None, name, show_ids[title]))
    l["coverage"] = {"collected": len(sec["entries"]), "total": 161}
    l["completeness"] = "complete"
    l["url"] = SIGNAL_PAGE
    l["note"] = "收录 Shows 媒体类型下 Genre 类全部 161 条 Gold 获奖记录（58 个类别、149 档节目；同一节目跨类别获奖按条目分别计入）。不含 Craft、Video Podcast、Silver/Bronze 与 Listener's Choice 徽记。"
    assert len(sec["entries"]) == 161, len(sec["entries"])
    replaced.add("signal-2026")

    # ---- Webby Awards 2026: 63/63 Podcasts Webby Winner records ----
    l = by_id["webby-2026"]
    sec = l["sections"][0]
    for title, ctype, cat in webby_new_rows:
        if ctype == "Individual Episode" or title in WEBBY_UNLINKED:
            sid = ""
        else:
            sid = show_ids[title]
        sec["entries"].append(entry(None, f"{cat} · {title}", sid))
    l["coverage"] = {"collected": len(sec["entries"]), "total": 63}
    l["completeness"] = "complete"
    l["url"] = WEBBY_PAGE
    l["note"] = "收录 Podcasts 全部 63 条 Webby Winner 记录（Shows 23、Limited-Series & Specials 8、Features 18、Individual Episode 14）；不含 People's Voice 徽记。Individual Episode 等单集/作品类条目保留作品名，不强行关联节目档案。"
    assert len(sec["entries"]) == 63, len(sec["entries"])
    replaced.add("webby-2026")

    # ---- New Edison / Podtrac back issues ----
    def ranked_list(lid, year, title, url, names, note):
        return {
            "id": lid, "outlet": "Edison Research at SSRS" if lid.startswith("edison") else "Podtrac",
            "year": year, "title": title, "url": url, "language": "en",
            "kind": "ranked", "sourceType": "audience_metric", "completeness": "complete",
            "coverage": {"collected": len(names), "total": len(names)}, "note": note,
            "sections": [{"name": "overall", "title": "", "ranked": True, "entries": [
                entry(i, n, show_ids[n]) for i, n in enumerate(names, 1)
            ]}],
        }

    for lid, year, title, url, names, note in edison_lists:
        new_lists.append(ranked_list(lid, year, title, url, names, note))
    for lid, year, title, url, names, note in podtrac_lists:
        new_lists.append(ranked_list(lid, year, title, url, names, note))

    data["lists"] = ordered_insert(data["lists"], new_lists, replaced)
    data["generatedAt"] = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")

    unresolved = [s["name"] for s in data["shows"] if not (s.get("feedUrl") or "").startswith(("http://", "https://"))]
    print(f"lists={len(data['lists'])} shows={len(data['shows'])} unresolved_feed={len(unresolved)} new_lists={len(new_lists)}")
    print("  unresolved:", ", ".join(unresolved))
    if args.dry_run:
        return 0
    with CACHE.open("w", encoding="utf-8", newline="\n") as f:
        json.dump(cache, f, ensure_ascii=False, indent=2)
    with OUT.open("w", encoding="utf-8", newline="\n") as f:
        json.dump(data, f, ensure_ascii=False, indent=2)
        f.write("\n")
    print(f"wrote {OUT}")
    return 0


if __name__ == "__main__":
    sys.exit(main())