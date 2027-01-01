#!/usr/bin/env python3
"""Merge the remaining 2026 year-end podcast lists into the archive snapshot.

Run after `add-year-end-2026.py` / `add-year-end-gaps.py`; idempotent by list id.
Only touches lists whose ids are in EXTRA_LISTS and shows referenced by them.
"""
from __future__ import annotations

import argparse
import concurrent.futures
import hashlib
import json
import re
import sys
import time
import unicodedata
import urllib.parse
import urllib.request
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OUT = Path(__file__).resolve().parent.parent / "data" / "year-end-lists.json"
CACHE = ROOT / "year_end_apple_cache.json"
NEWSROOM = "https://www.apple.com/newsroom/2026/11/apple-podcasts-reveals-the-top-shows-of-2026-and-introduces-replay/"

# Entry tuples are either:
#   (rank, listed_name, show_key)           -> show list
#   (rank, episode_title, show_subtitle)    -> episode list
#   (rank, channel_name, "")                -> channel list
SHOW_LISTS = [
    {
        "id": "nytimes-2026",
        "outlet": "The New York Times",
        "title": "13 Podcasts That Captivated Us in 2026",
        "url": "https://www.nytimes.com/2026/12/28/arts/favorite-podcasts-best-of-the-year.html",
        "kind": "unranked",
        "sourceType": "editorial",
        "ranked": False,
        "entries": [
            (None, "What to Carry, What to Burn", "What to Carry, What to Burn"),
            (None, "Let the Girls Play!", "Let the Girls Play!"),
            (None, "Dish", "Dish"),
            (None, "Signal Hill", "Signal Hill"),
            (None, "Woo Woo with Rachel Dratch", "Woo Woo with Rachel Dratch"),
            (None, "Radio Ambulante", "Radio Ambulante"),
            (None, "AI: A New Kind of Being", "AI: A New Kind of Being"),
            (None, "Right Answers Mostly", "Right Answers Mostly"),
            (None, "The Big Dig: Mitt & Ted, a Healthcare Story", "The Big Dig: Mitt & Ted, a Healthcare Story"),
            (None, "Libero", "Libero"),
            (None, "The Lonely Island and Seth Meyers Podcast", "The Lonely Island and Seth Meyers Podcast"),
            (None, "Creation Myth", "Creation Myth"),
            (None, "Dig: The Girls", "Dig: The Girls"),
        ],
    },
    {
        "id": "esquire-2026",
        "outlet": "Esquire",
        "title": "The 10 Best Podcasts of 2026",
        "url": "https://www.esquire.com/entertainment/a74774949/best-podcasts-2026/",
        "kind": "ranked",
        "sourceType": "editorial",
        "ranked": True,
        "entries": [
            (1, "Handsome", "Handsome"),
            (2, "HardLore", "HardLore"),
            (3, "Jeselnik Book Club", "Jeselnik Book Club"),
            (4, "Pablo Torre Finds Out", "Pablo Torre Finds Out"),
            (5, "Funny You Ask with Ike Barinholtz", "Funny You Ask with Ike Barinholtz"),
            (6, "Office Hours Live with Tim Heidecker", "Office Hours Live with Tim Heidecker"),
            (7, "We Love Trash", "We Love Trash"),
            (8, "Welcome to Night Vale", "Welcome to Night Vale"),
            (9, "American Hysteria", "American Hysteria"),
            (10, "Behind the Bastards", "Behind the Bastards"),
        ],
    },
    {
        "id": "rollingstone-2026",
        "outlet": "Rolling Stone",
        "title": "10 Best New Podcasts of 2026",
        "url": "https://www.rollingstone.com/culture/culture-lists/best-new-podcasts-2026-1235680902/",
        "kind": "unranked",
        "sourceType": "editorial",
        "ranked": False,
        "entries": [
            (None, "The Book Club", "The Book Club"),
            (None, "Dan Taberski’s Manifesto", "Dan Taberski’s Manifesto"),
            (None, "The Devil’s Quarry", "The Devil’s Quarry"),
            (None, "Freedom Needs a Soundtrack", "Freedom Needs a Soundtrack"),
            (None, "Gerbil", "Gerbil"),
            (None, "The Idiot", "The Idiot"),
            (None, "Pop Syllabus", "Pop Syllabus"),
            (None, "Paper Trail", "Paper Trail"),
            (None, "Reaching Out", "Reaching Out"),
            (None, "The Secret World of Roald Dahl", "The Secret World of Roald Dahl"),
        ],
    },
    {
        "id": "iheart-top-2026",
        "outlet": "iHeartRadio",
        "title": "Top Podcasts of 2026",
        "url": "https://news.iheart.com/charts/top-podcasts-of-the-year/top-podcasts-of-2026/",
        "kind": "ranked",
        "sourceType": "platform_chart",
        "ranked": True,
        "completeness": "partial",
        "coverage_total": 100,
        "note": "原榜为 iHeartRadio 2026 年收听量 Top 100；官方未公开可抓取的完整榜单页面，当前仅收录新闻稿确认的前 10 名，以及另 21 档点名上榜但未公布名次的节目。",
        "extra_sections": [
            {
                "name": "mentioned",
                "title": "其余上榜（未公布名次）",
                "ranked": False,
                "entries": [
                    (None, "My Favorite Murder", "My Favorite Murder"),
                    (None, "Morbid", "Morbid"),
                    (None, "Snapped", "Snapped"),
                    (None, "48 Hours", "48 Hours"),
                    (None, "Up First", "Up First"),
                    (None, "The Daily", "The Daily"),
                    (None, "The Ben Shapiro Show", "The Ben Shapiro Show"),
                    (None, "The Megyn Kelly Show", "The Megyn Kelly Show"),
                    (None, "SmartLess", "SmartLess"),
                    (None, "Good Hang with Amy Poehler", "Good Hang with Amy Poehler"),
                    (None, "This Past Weekend w/ Theo Von", "This Past Weekend w/ Theo Von"),
                    (None, "The Herd with Colin Cowherd", "The Herd with Colin Cowherd"),
                    (None, "New Heights with Jason & Travis Kelce", "New Heights with Jason & Travis Kelce"),
                    (None, "On Purpose with Jay Shetty", "On Purpose with Jay Shetty"),
                    (None, "The Mel Robbins Podcast", "The Mel Robbins Podcast"),
                    (None, "The Ramsey Show", "The Ramsey Show"),
                    (None, "Joel Osteen Podcast", "Joel Osteen Podcast"),
                    (None, "Stuff You Missed in History Class", "Stuff You Missed in History Class"),
                    (None, "Mojo In The Morning", "Mojo In The Morning"),
                    (None, "The Bobby Bones Show", "The Bobby Bones Show"),
                    (None, "The Steve Harvey Morning Show", "The Steve Harvey Morning Show"),
                ],
            }
        ],
        "entries": [
            (1, "Stuff You Should Know", "Stuff You Should Know"),
            (2, "Dateline NBC", "Dateline NBC"),
            (3, "The Breakfast Club", "The Breakfast Club"),
            (4, "Love Trapped", "Love Trapped"),
            (5, "The Joe Rogan Experience", "The Joe Rogan Experience"),
            (6, "Betrayal", "Betrayal"),
            (7, "Hey Jonas!", "Hey Jonas!"),
            (8, "ok storytime", "ok storytime"),
            (9, "The Clay Travis and Buck Sexton Show", "The Clay Travis and Buck Sexton Show"),
            (10, "Las Culturistas with Matt Rogers and Bowen Yang", "Las Culturistas with Matt Rogers and Bowen Yang"),
        ],
    },
    {
        "id": "astra-2026",
        "outlet": "Astra Podcast Awards",
        "title": "2026 Astra Podcast Awards Winners",
        "url": "https://theastras.com/2026-astra-podcast-awards-winners/",
        "kind": "unranked",
        "sourceType": "industry_award",
        "ranked": False,
        "entries": [
            (None, "Podcast of the Year · Literally! With Rob Lowe", "Literally! With Rob Lowe"),
            (None, "Best Beauty & Fashion Podcast · Breaking Beauty", "Breaking Beauty"),
            (None, "Best Book Podcast · It Was A Book First", "It Was A Book First"),
            (None, "Best Celebrity Podcast · Good Hang with Amy Poehler", "Good Hang with Amy Poehler"),
            (None, "Best Comedy Podcast · SmartLess", "SmartLess"),
            (None, "Best Family and Parenting Podcast · This is So Awkward", "This is So Awkward"),
            (None, "Best Film Podcast · Filmspotting", "Filmspotting"),
            (None, "Best Game Podcast · Critical Role Podcast", "Critical Role Podcast"),
            (None, "Best Health and Wellness Podcast · Well to Do With Andi Lew", "Well to Do With Andi Lew"),
            (None, "Best Member Podcast · Hallmarkies", "Hallmarkies"),
            (None, "Best Pop Culture Podcast · The Black Guy Who Tips", "The Black Guy Who Tips"),
            (None, "Best Science Podcast · DoctoRx Unscripted", "DoctoRx Unscripted"),
            (None, "Best Scripted Podcast · Violet’s Shadow Murder Mysteries", "Violet’s Shadow Murder Mysteries"),
            (None, "Best Sports Podcast · Jenkins & Jones", "Jenkins & Jones"),
            (None, "Best Topical News Podcast · Interesting Things with JC", "Interesting Things with JC"),
            (None, "Best True Crime Podcast · Black True Crime", "Black True Crime"),
            (None, "Best TV Podcast · The Greatest Generation", "The Greatest Generation"),
        ],
    },
    {
        "id": "apple-us-shared-2026",
        "outlet": "Apple Podcasts 美国",
        "title": "2026 Most Shared Shows",
        "url": NEWSROOM,
        "kind": "ranked",
        "sourceType": "platform_chart",
        "ranked": True,
        "entries": [
            (1, "Love Trapped", "Love Trapped"),
            (2, "The Telepathy Tapes", "The Telepathy Tapes"),
            (3, "The Daily", "The Daily"),
            (4, "The Mel Robbins Podcast", "The Mel Robbins Podcast"),
            (5, "The Bible in a Year (with Fr. Mike Schmitz)", "The Bible in a Year (with Fr. Mike Schmitz)"),
            (6, "Dolly Parton’s America", "Dolly Parton’s America"),
            (7, "Crime Junkie", "Crime Junkie"),
            (8, "Live Free with Josh Howerton", "Live Free with Josh Howerton"),
            (9, "Huberman Lab", "Huberman Lab"),
            (10, "The Rest Is History", "The Rest Is History"),
        ],
    },
    {
        "id": "apple-us-subscriber-2026",
        "outlet": "Apple Podcasts 美国",
        "title": "2026 Top Subscriber Shows",
        "url": NEWSROOM,
        "kind": "ranked",
        "sourceType": "platform_chart",
        "ranked": True,
        "entries": [
            (1, "The Daily", "The Daily"),
            (2, "Apple News+ Narrated", "Apple News+ Narrated"),
            (3, "The Ezra Klein Show", "The Ezra Klein Show"),
            (4, "Adrift", "Adrift"),
            (5, "Unicorn Girl", "Unicorn Girl"),
            (6, "Dateline NBC", "Dateline NBC"),
            (7, "The New York Times Narrated", "The New York Times Narrated"),
            (8, "Serial", "Serial"),
            (9, "The Interview", "The Interview"),
            (10, "Scamtown", "Scamtown"),
        ],
    },
]

NON_SHOW_LISTS = [
    {
        "id": "apple-us-shared-episodes-2026",
        "subject": "episode",
        "outlet": "Apple Podcasts 美国",
        "title": "2026 Most Shared Episodes",
        "url": NEWSROOM,
        "kind": "ranked",
        "sourceType": "platform_chart",
        "ranked": True,
        "entries": [
            (1, "“A.I. Is Outsmarting Its Creators”", "The Daily"),
            (2, "“The Ultimate Guide to Women’s Sexual Health, Hormone Replacement Therapy (HRT) & Menopause”", "The Mel Robbins Podcast"),
            (3, "“The Biggest THREAT to Christianity is Happening RIGHT NOW (ft. Philip Anthony Mitchell)”", "Live Free with Josh Howerton"),
            (4, "“#293: Jeremiah Johnston - Codex Vaticanus, Book of Enoch and the Resurrection of Jesus”", "The Shawn Ryan Show"),
            (5, "“Can James Talarico Reclaim Christianity for the Left?”", "The Ezra Klein Show"),
            (6, "“Trader Joe’s”", "Acquired"),
            (7, "“America’s Most Hated Bachelor | EP 1”", "Love Trapped"),
            (8, "“Women’s sexual health: desire, arousal, and orgasms, navigating perimenopause, and enhancing satisfaction | Sally Greenwald, M.D., M.P.H.”", "The Peter Attia Drive"),
            (9, "“WARNING: AI Voice Cloning and Virtual Kidnappings”", "Crime Junkie"),
            (10, "“Unveiling the Hidden World of Telepathic Communication in a Silenced Community”", "The Telepathy Tapes"),
        ],
    },
    {
        "id": "apple-us-episodes-2026",
        "subject": "episode",
        "outlet": "Apple Podcasts 美国",
        "title": "2026 Top Episodes",
        "url": NEWSROOM,
        "kind": "ranked",
        "sourceType": "platform_chart",
        "ranked": True,
        "entries": [
            (1, "“MURDERED: Brittany McGlone”", "Crime Junkie"),
            (2, "“America’s Most Hated Bachelor | EP 1”", "Love Trapped"),
            (3, "“Steve Carell”", "Good Hang with Amy Poehler"),
            (4, "“#2404 - Elon Musk”", "The Joe Rogan Experience"),
            (5, "“A Good Night for Democrats”", "The Daily"),
            (6, "“Jennifer Lawrence”", "SmartLess"),
            (7, "“Breaking Point”", "Dateline NBC"),
            (8, "“Jessi Draper: Blackmail, Orgies & Escorts”", "Call Her Daddy"),
            (9, "“A Death in the Family”", "Trace of Suspicion"),
            (10, "“In The Dark | EP 1 | Saskia’s Story”", "Betrayal"),
        ],
    },
    {
        "id": "apple-us-channels-2026",
        "subject": "channel",
        "outlet": "Apple Podcasts 美国",
        "title": "2026 Top Channels",
        "url": NEWSROOM,
        "kind": "ranked",
        "sourceType": "platform_chart",
        "ranked": True,
        "entries": [
            (1, "SiriusXM Podcasts", ""),
            (2, "The New York Times", ""),
            (3, "Audiochuck", ""),
            (4, "Wondery", ""),
            (5, "iHeartPodcasts", ""),
            (6, "Dateline NBC", ""),
            (7, "NPR Podcasts", ""),
            (8, "Dear Media", ""),
            (9, "Vox Media Podcast Network", ""),
            (10, "iHeart True Crime", ""),
        ],
    },
]

# Optional manual overrides for tricky / ambiguous show names.
SHOW_SPECS = {
    "The Big Dig: Mitt & Ted, a Healthcare Story": {
        "lookup": 1705087719,
        "aliases": ["The Big Dig Season 4: Mitt & Ted, a healthcare story"],
    },
    "My Favorite Murder": {
        "lookup": 1074507850,
        "aliases": ["My Favorite Murder with Karen Kilgariff and Georgia Hardstark"],
    },
    "Snapped": {
        "lookup": 1145089790,
        "aliases": ["Snapped: Women Who Murder"],
    },
    "Critical Role Podcast": {
        "lookup": 1453805439,
        "aliases": ["Critical Role"],
    },
    "Hallmarkies": {
        "lookup": 1296728288,
        "aliases": ["Hallmarkies Podcast"],
    },
    "Well to Do With Andi Lew": {
        "lookup": 1626399301,
        "aliases": ["Well To Do"],
    },
    "The Ben Shapiro Show": {"lookup": 1047335260},
    "Dig: The Girls": {"unresolved": True},
}


def norm(s: str) -> str:
    s = unicodedata.normalize("NFKC", s).lower().replace("&", "and")
    return re.sub(r"[^0-9a-z\u4e00-\u9fff]+", "", s)


def query_variants(name: str) -> list[str]:
    out = [name]
    for sep in [" | ", "｜", "：", ":", " - ", " – ", "…", "...", " (with "]:
        if sep in name:
            head = name.split(sep, 1)[0].strip()
            if len(norm(head)) >= 2:
                out.append(head)
                break
    return list(dict.fromkeys([v.strip() for v in out if v.strip()]))


def request_json(url: str) -> dict:
    last = None
    for attempt in range(4):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": "MyTranscript/0.1"})
            with urllib.request.urlopen(req, timeout=25) as resp:
                return json.load(resp)
        except Exception as exc:  # noqa: BLE001
            last = exc
            time.sleep([2, 5, 10][min(attempt, 2)])
    raise last or RuntimeError("request failed")


def fetch_search(term: str, country: str) -> list[dict]:
    url = "https://itunes.apple.com/search?" + urllib.parse.urlencode(
        {"media": "podcast", "entity": "podcast", "limit": "8", "term": term, "country": country}
    )
    return request_json(url).get("results", [])


def fetch_lookup(apple_id: int | str) -> dict | None:
    url = "https://itunes.apple.com/lookup?" + urllib.parse.urlencode({"id": str(apple_id), "country": "us"})
    results = request_json(url).get("results", [])
    return results[0] if results else None


def pick_hit(results: list[dict], names: list[str]) -> dict | None:
    targets = {norm(n): i for i, n in enumerate(names) if n.strip()}
    bases: list[str] = []
    for n in names:
        for v in query_variants(n):
            nv = norm(v)
            if nv and nv not in bases:
                bases.append(nv)
    best = None
    for idx, r in enumerate(results):
        if not r.get("collectionName") or not r.get("feedUrl"):
            continue
        n = norm(r.get("collectionName") or "")
        score = 0
        if n in targets:
            score = 100
        elif n in bases:
            score = 94
        else:
            for b in bases:
                if len(b) >= 4 and (n.startswith(b) or b.startswith(n)):
                    ratio = min(len(n), len(b)) / max(len(n), len(b))
                    if ratio >= 0.65:
                        score = 84 + int(ratio * 8)
                        break
        if score >= 88 and (best is None or score > best[0] or (score == best[0] and idx < best[1])):
            best = (score, idx, r)
    return best[2] if best else None


def record_from_apple(hit: dict | None, note: str) -> dict:
    if not hit:
        return {"resolution": "unresolved", "resolutionNote": note}
    return {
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


def resolve_show(key: str, entry_names: list[str], cache: dict) -> dict:
    spec = SHOW_SPECS.get(key, {})
    cache_key = f"extra26|{key}"
    rec = cache.get(cache_key)
    if rec:
        return dict(rec)
    if spec.get("unresolved"):
        rec = record_from_apple(None, "unresolved")
        cache[cache_key] = rec
        return dict(rec)
    if spec.get("lookup"):
        try:
            hit = fetch_lookup(spec["lookup"])
        except Exception:  # noqa: BLE001
            hit = None
        rec = record_from_apple(hit, f"lookup:{spec['lookup']}")
        cache[cache_key] = rec
        return dict(rec)
    names = [key] + list(spec.get("aliases", [])) + entry_names
    hit = None
    note = "unresolved"
    for term in query_variants(key)[:2]:
        for country in ["us", "gb", "au", "ca"]:
            try:
                results = fetch_search(term, country)
            except Exception:  # noqa: BLE001
                continue
            hit = pick_hit(results, names)
            if hit:
                note = f"{country}:{term}:matched"
                break
        if hit:
            break
    rec = record_from_apple(hit, note)
    cache[cache_key] = rec
    return dict(rec)


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()

    data = json.loads(OUT.read_text(encoding="utf-8"))
    cache = json.loads(CACHE.read_text(encoding="utf-8")) if CACHE.exists() else {}
    extra_ids = {x["id"] for x in SHOW_LISTS + NON_SHOW_LISTS}
    old_lists = [l for l in data["lists"] if l.get("id") not in extra_ids]

    referenced = {
        e["showId"]
        for l in old_lists
        for sec in l.get("sections", [])
        for e in sec.get("entries", [])
        if e.get("showId")
    }
    base_shows = [s for s in data["shows"] if s["id"] in referenced]
    taken = {s["id"] for s in base_shows}
    by_norm: dict[str, dict] = {}
    for s in base_shows:
        by_norm[norm(s["name"])] = s
        for a in s.get("aliases", []):
            by_norm.setdefault(norm(a), s)

    # Gather show keys + listed names from all show lists (incl. iHeart mention section).
    entry_names: dict[str, list[str]] = {}
    for l in SHOW_LISTS:
        rows = list(l["entries"])
        for extra in l.get("extra_sections", []):
            rows += list(extra["entries"])
        for _, listed, key in rows:
            entry_names.setdefault(key, [])
            if listed not in entry_names[key]:
                entry_names[key].append(listed)

    show_ids: dict[str, str] = {}
    pending: list[tuple[str, list[str]]] = []
    for key, names in entry_names.items():
        existing = None
        for n in [key] + names:
            existing = by_norm.get(norm(n))
            if existing:
                break
        if existing:
            show_ids[key] = existing["id"]
        else:
            pending.append((key, names))

    print(f"resolving {len(pending)} new shows (cache {len(cache)})...")
    new_shows = []
    with concurrent.futures.ThreadPoolExecutor(max_workers=4) as ex:
        futs = {ex.submit(resolve_show, key, names, cache): key for key, names in pending}
        for fut in concurrent.futures.as_completed(futs):
            key = futs[fut]
            rec = fut.result()
            sid = slug_id(key, taken)
            show_ids[key] = sid
            aliases = list(SHOW_SPECS.get(key, {}).get("aliases", []))
            for n in entry_names[key]:
                if n != key and n not in aliases:
                    aliases.append(n)
            ok = rec.get("feedUrl", "").startswith(("http://", "https://"))
            new_shows.append(
                {
                    "id": sid,
                    "name": key,
                    "language": "en",
                    "aliases": aliases,
                    "feedUrl": rec.get("feedUrl") or None,
                    "artwork": rec.get("artwork") or None,
                    "author": rec.get("author") or None,
                    "genre": rec.get("genre") or None,
                    "episodeCount": rec.get("episodeCount") or 0,
                    "appleId": rec.get("appleId"),
                    "appleName": rec.get("appleName") or None,
                    "appleUrl": rec.get("appleUrl") or None,
                    "resolution": "apple" if ok else "unresolved",
                    "resolutionNote": rec.get("resolutionNote") or "",
                }
            )
            print(
                f"  {key}: {rec.get('resolution')} | {rec.get('appleName') or '-'} | "
                f"{'feed' if ok else 'NO FEED'} | art={'yes' if rec.get('artwork') else 'no'}"
            )

    new_lists: list[dict] = []
    for l in SHOW_LISTS:
        sections = []
        total = 0

        def section_from(rows: list[tuple], sname: str, stitle: str, sranked: bool):
            out = []
            for i, (rank, listed, key) in enumerate(rows, start=1):
                out.append(
                    {
                        "rank": i if sranked else rank,
                        "name": listed,
                        "showId": show_ids[key],
                    }
                )
            return {"name": sname, "title": stitle, "ranked": sranked, "entries": out}

        main_sec = section_from(l["entries"], "overall", "", l["ranked"])
        sections.append(main_sec)
        total += len(main_sec["entries"])
        for extra in l.get("extra_sections", []):
            sec = section_from(extra["entries"], extra["name"], extra["title"], extra["ranked"])
            sections.append(sec)
            total += len(sec["entries"])
        new_lists.append(
            {
                "id": l["id"],
                "outlet": l["outlet"],
                "year": 2026,
                "title": l["title"],
                "url": l["url"],
                "language": "en",
                "kind": l["kind"],
                "sourceType": l["sourceType"],
                "completeness": l.get("completeness", "complete"),
                "coverage": {"collected": total, "total": l.get("coverage_total", total)},
                "note": l.get("note", ""),
                "sections": sections,
            }
        )

    for l in NON_SHOW_LISTS:
        entries = [
            {
                "rank": i if l["ranked"] else None,
                "name": name,
                "subtitle": subtitle,
                "showId": "",
            }
            for i, (_, name, subtitle) in enumerate(l["entries"], start=1)
        ]
        new_lists.append(
            {
                "id": l["id"],
                "outlet": l["outlet"],
                "year": 2026,
                "title": l["title"],
                "url": l["url"],
                "language": "en",
                "subject": l["subject"],
                "kind": l["kind"],
                "sourceType": l["sourceType"],
                "completeness": "complete",
                "coverage": {"collected": len(entries), "total": len(entries)},
                "note": "",
                "sections": [
                    {"name": "overall", "title": "", "ranked": l["ranked"], "entries": entries}
                ],
            }
        )

    # Insert new 2026 lists ahead of the existing 2026 batch, preserving existing order.
    first_2026 = next((i for i, l in enumerate(old_lists) if l.get("year") == 2026), 0)
    data["lists"] = old_lists[:first_2026] + new_lists + old_lists[first_2026:]
    data["shows"] = base_shows + sorted(new_shows, key=lambda s: s["name"].lower())
    data["generatedAt"] = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")

    # Keep official source URLs on the pre-existing 2026 lists.
    for l in data["lists"]:
        if l.get("id") in ("spotify-global-2026", "spotify-us-2026"):
            l["url"] = "https://newsroom.spotify.com/2026-12-02/2026-wrapped-top-artists-songs-albums-podcasts-audiobooks/"
        if l.get("id") == "apple-us-2026":
            l["url"] = NEWSROOM

    unresolved = [
        s["name"]
        for s in data["shows"]
        if not (s.get("feedUrl") or "").startswith(("http://", "https://"))
    ]
    print(
        f"lists={len(data['lists'])} entries={sum(l['coverage']['collected'] for l in data['lists'])} "
        f"shows={len(data['shows'])} unresolved={len(unresolved)}"
    )
    if unresolved:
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
