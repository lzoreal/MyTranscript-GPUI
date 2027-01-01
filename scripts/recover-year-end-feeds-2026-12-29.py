#!/usr/bin/env python3
"""Recover public RSS feeds for Apple-mapped no-feed year-end archive shows (2026-12-29 audit).

Every feed below was HTTP 200, parsed as podcast RSS, had valid audio enclosures,
and matched the expected show (or parent series feed containing its episodes).
Run from repo root: python scripts/recover-year-end-feeds-2026-12-29.py
"""
import json
import os
from datetime import datetime, timezone

ART = "manual:web:art19"
UPDATES = {
    "a-slight-change-of-plans": {
        "feedUrl": "https://www.omnycontent.com/d/playlist/e73c998e-6e60-432f-8610-ae210140c5b1/0f1283e2-80fe-460b-b157-ae3900375d38/d548f2c1-d522-4aa8-9ff3-ae3900375d41/podcast.rss",
        "resolutionNote": "manual:1561860622:web-feed:omny",
    },
    "all-music-is-black-music": {
        "feedUrl": "https://feeds.simplecast.com/1453hZFC",
        "resolutionNote": "manual:web:simplecast",
    },
    "are-you-afraid-of-the-dark-the-official-podcast": {
        "feedUrl": "https://rss.art19.com/are-you-afraid-of-the-dark-the-official-podcast",
        "resolutionNote": ART,
    },
    "billie-was-a-black-woman": {
        "feedUrl": "https://rss.art19.com/billie-was-a-black-woman",
        "resolutionNote": ART,
    },
    "dear-poetry": {
        "feedUrl": "https://rss.art19.com/dear-poetry",
        "resolutionNote": ART,
    },
    "dodger-blue-dream": {
        "feedUrl": "https://rss.libsyn.com/shows/633439/destinations/5592724.xml",
        "appleId": 1737629802,
        "appleName": "Dodger Blue Dream",
        "appleUrl": "https://podcasts.apple.com/us/podcast/dodger-blue-dream/id1737629802?uo=4",
        "episodeCount": 130,
        "resolution": "apple",
        "resolutionNote": "search:us:1737629802",
    },
    "first-conviction": {
        "feedUrl": "https://www.omnycontent.com/d/playlist/c7d3b33c-f943-4afb-8665-b0b200e579f7/fc4fa259-0599-486a-87be-b24900bf29c3/40d01f96-e404-4786-ad12-b24900bf29df/podcast.rss",
        "resolutionNote": "manual:1861406433:parent-feed:107923803",
    },
    "kym": {
        "feedUrl": "https://rss.art19.com/kym",
        "resolutionNote": ART,
    },
    "killing-hollywood-the-cotton-club-murder": {
        "feedUrl": "https://rss.art19.com/killing-hollywood",
        "resolutionNote": ART,
    },
    "maejor-frequency": {
        "feedUrl": "https://rss.art19.com/maejor-frequency",
        "resolutionNote": ART,
    },
    "the-ben-shapiro-show": {
        "feedUrl": "https://feeds.megaphone.fm/BVDWV5370667266",
        "resolution": "manual",
        "resolutionNote": "manual:web:megaphone",
    },
    "pink-card": {
        "feedUrl": "https://feeds.megaphone.fm/ESP5765452710",
        "resolutionNote": "manual:parent-feed:1244784611 (30 for 30 Podcasts)",
    },
    "racism-in-health-the-harms-of-biased-medicine": {
        "feedUrl": "https://feeds.acast.com/public/shows/0185cea5-9e3b-4b82-a887-26f91f92765f",
        "resolutionNote": "manual:parent-feed:81934659 (Nature Podcast)",
    },
    "the-boy-in-the-water": {
        "feedUrl": "https://feeds.acast.com/public/shows/657cccfdd39db4001633e51b",
        "resolutionNote": "manual:parent-feed:1691056155 (DELVE)",
    },
    "the-runaway-princesses": {
        "feedUrl": "https://feeds.megaphone.fm/CNE3915766304",
        "resolutionNote": "manual:parent-feed:1148175292 (In The Dark)",
    },
}


def main():
    paths = ["data/year-end-lists.json", "assets/year-end-lists.json"]
    data = json.load(open(paths[0], encoding="utf-8"))
    by_id = {s["id"]: s for s in data["shows"]}
    missing = [sid for sid in UPDATES if sid not in by_id]
    assert not missing, f"unknown show ids: {missing}"
    changed = False
    for sid, fields in UPDATES.items():
        show = by_id[sid]
        for key, value in fields.items():
            if show.get(key) != value:
                show[key] = value
                changed = True
    if changed:
        data["generatedAt"] = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
        for path in paths:
            tmp = path + ".tmp"
            with open(tmp, "w", encoding="utf-8", newline="\n") as fh:
                json.dump(data, fh, ensure_ascii=False, indent=2)
                fh.write("\n")
            os.replace(tmp, path)
    print(f"updated={len(UPDATES)} changed={changed} generatedAt={data['generatedAt']}")


if __name__ == "__main__":
    main()
