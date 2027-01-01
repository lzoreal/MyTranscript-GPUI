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


# Verified web-search overrides for shows whose Apple entry has no feed or has been renamed.
# Several publishers reused the same feed for a successor show; the archive keeps the old episodes.
FEED_OVERRIDES = {
    "The Gauguin Dilemma": {
        "feedUrl": "https://feeds.acast.com/public/shows/the-gauguin-dilemma",
        "appleName": "National Gallery of Australia",
        "artwork": "https://assets.pippa.io/shows/66721a515d053f5ca3757501/1795152974861-3fd2169f-96d9-47d0-aeb7-6a1d2d52b0ea.jpeg",
        "author": "National Gallery of Australia",
        "genre": "Arts",
        "episodeCount": 11,
    },
    "My So-Called Midlife with Reshma Saujani": {
        "feedUrl": "https://feeds.megaphone.fm/LEME8415474108",
        "appleName": "Fight Like a Mother with Reshma Saujani",
        "artwork": "https://is1-ssl.mzstatic.com/image/thumb/Podcasts221/v4/e6/f8/cf/e6f8cf86-581d-ab32-f761-5821e6f29409/mza_12533298111461356135.jpeg/600x600bb.jpg",
        "author": "Lemonada Media",
        "genre": "Society & Culture",
        "episodeCount": 83,
    },
    "ParentData with Emily Oster": {
        "feedUrl": "https://www.omnycontent.com/d/playlist/e73c998e-6e60-432f-8610-ae210140c5b1/dceb4817-4846-442b-83bb-b3d801515725/13edb26a-7d1d-4f1c-b241-b3d801515735/podcast.rss",
        "appleName": "Wellness, Actually with Emily Oster & Perry Wilson, MD",
        "artwork": "https://is1-ssl.mzstatic.com/image/thumb/Podcasts211/v4/1f/d9/20/1fd9201d-7cc7-4ea7-deea-2526e8884706/mza_5593906221020459281.jpg/600x600bb.jpg",
        "author": "iHeartPodcasts",
        "genre": "Health & Fitness",
        "episodeCount": 133,
    },
    "WorkLife with Adam Grant": {
        "feedUrl": "https://feeds.acast.com/public/shows/67585d9cc705e441796ddaf6",
        "appleName": "Worklife with Molly Graham",
        "artwork": "https://is1-ssl.mzstatic.com/image/thumb/Podcasts221/v4/42/9e/13/429e13c5-6109-0501-ae45-393498ee9672/mza_8552911192466246567.jpeg/600x600bb.jpg",
        "author": "TED",
        "genre": "Business",
        "episodeCount": 305,
    },
    "Finally! A Show About Women That Isn't Just a Thinly Veiled Aspirational Nightmare": {
        "feedUrl": "https://www.omnycontent.com/d/playlist/e73c998e-6e60-432f-8610-ae210140c5b1/bc41982e-6d6d-4740-b09b-b118014cbbc8/0302021f-0f60-4a4b-8932-b118014d0e40/podcast.rss",
        "appleName": "Finally! A Show",
        "artwork": "https://www.omnycontent.com/d/programs/e73c998e-6e60-432f-8610-ae210140c5b1/bc41982e-6d6d-4740-b09b-b118014cbbc8/image.jpg?t=1771611237&size=Large",
        "author": "iHeartPodcasts",
        "genre": "Society & Culture",
        "episodeCount": 17,
    },
    "GQ Talk": {
        "feedUrl": "https://c.qingting.fm/podcast/v1/vchannels/318085",
        "appleName": "智族Talk",
        "artwork": "https://pic.qtfm.cn/device/be254790b4db478094a42f76eb0e7df8/1724323376809_339XRWCda.jpg",
        "author": "智族Talk",
        "genre": "Society & Culture",
        "episodeCount": 91,
    },
    "卫诗婕 | 商业漫谈 Jane's talk": {
        "feedUrl": "https://www.ximalaya.com/album/82977187.xml",
        "appleName": "卫诗婕 漫谈Light the Star",
        "artwork": "https://imagev2.xmcdn.com/storages/ab5f-audiofreehighqps/E4/85/GKwRIRwO4uINAAL5wAUEZ7F5.jpeg!op_type=3&columns=3000&rows=3000",
        "author": "卫诗婕_",
        "genre": "Technology",
        "episodeCount": 93,
    },
}


# Cover art for read-only shows that have no public RSS feed (e.g. paid/Xiaoyuzhou exclusive).
ARTWORK_OVERRIDES = {
    "Jerry Springer: Final Thoughts": "https://is1-ssl.mzstatic.com/image/thumb/Podcasts211/v4/12/7e/d5/127ed58a-84b5-2304-5d54-81655135d8ba/mza_6299382161170729738.jpeg/600x600bb.jpg",
    "Not A Very Good Murderer": "https://content.production.cdn.art19.com/images/25/7b/c4/46/257bc446-2cb7-4def-8f4e-21572a868842/31ee214e8c8687c7f7889950bd4c36c30b25ef72320bdcae978450bb24c8f6be710057b1763d082092ef5aa71624485fa6bffcb61972d8992184e85acd727c71.jpeg",
    "重重电波": "https://image.xyzcdn.net/Fs7T_c7newMzQOPMnPyiNkVuvH3B.png",
    "GQ实验室": "https://is1-ssl.mzstatic.com/image/thumb/Podcasts221/v4/a0/b1/44/a0b1444b-d295-d7b4-9450-65d1918a43e7/mza_1150395707154436440.jpg/600x600bb.jpg",
    "Knock Knock 世界": "https://image.xyzcdn.net/loAAU_0WcZA3bm-9Sba9sIm2G6i6.jpg",
    "博物聊天中心": "https://image.xyzcdn.net/Fs8xPKEOqvNTHe36dUA5dfrVG8oU.jpg",
    "杜素娟的会客厅": "https://image.xyzcdn.net/FknKoeMSuNP4MS7Xeaj-dGnrGBuo.jpg",
    "杨笠小红": "https://image.xyzcdn.net/FgM8JkA07dyXPE413kTooS9DLmUw.jpg",
    "负一楼": "https://is1-ssl.mzstatic.com/image/thumb/Podcasts221/v4/36/39/b8/3639b855-5e02-94fb-54a2-9c9ca0894e75/mza_7640310764930646605.jpg/600x600bb.jpg",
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
        manual = FEED_OVERRIDES.get(name)
        if manual:
            r = {**r, **manual}
        if not r.get("artwork"):
            r["artwork"] = ARTWORK_OVERRIDES.get(name)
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
                "resolution": "manual" if manual else ("apple" if ok else "unresolved"),
                "resolutionNote": "manual:web" if manual else (r.get("reason") or ""),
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