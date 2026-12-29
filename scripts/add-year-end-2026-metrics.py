#!/usr/bin/env python3
"""Add the remaining audience-metric, Apple, iHeart and awards lists.

Idempotent by list id. Replaces iHeart's partial 2026 list with the complete
Top 100 and appends new lists/shows without rewriting unrelated records.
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
OUT = ROOT / "data" / "year-end-lists.json"
CACHE = ROOT / "year_end_apple_cache.json"

APPLE_2025 = "https://www.apple.com/newsroom/2025/11/apple-podcasts-unveils-the-most-popular-shows-and-trends-of-2025/"
APPLE_CN_2026 = "https://podcasts.apple.com/cn/multi-room/6820670547"
EDISON_URL = "https://ssrs.com/news/the-top-50-podcasts-in-the-u-s-q3-2026/"
PODTRAC_URL = "https://analytics.podtrac.com/podcast-rankings"
GOLDEN_GLOBES_URL = "https://goldenglobes.com/articles/good-hang-with-amy-poehler-wins-the-first-golden-globe-for-best-podcast/"
BRITISH_PODCAST_AWARDS_URL = "https://www.britishpodcastawards.com/winners-2026"

IHEART_TOP_100 = [
    ("Stuff You Should Know", "Stuff You Should Know"),
    ("Dateline NBC", "Dateline NBC"),
    ("The Breakfast Club", "The Breakfast Club"),
    ("Love Trapped", "Love Trapped"),
    ("The Joe Rogan Experience", "The Joe Rogan Experience"),
    ("Betrayal Season 6", "Betrayal"),
    ("Hey Jonas!", "Hey Jonas!"),
    ("ok storytime", "ok storytime"),
    ("The Clay Travis and Buck Sexton Show", "The Clay Travis and Buck Sexton Show"),
    ("Las Culturistas with Matt Rogers and Bowen Yang", "Las Culturistas"),
    ("SmartLess", "SmartLess"),
    ("Mojo In The Morning", "Mojo In The Morning"),
    ("On Purpose with Jay Shetty", "On Purpose with Jay Shetty"),
    ("The Herd with Colin Cowherd", "The Herd with Colin Cowherd"),
    ("The Questlove Show", "The Questlove Show"),
    ("My Favorite Murder with Karen Kilgariff and Georgia Hardstark", "My Favorite Murder"),
    ("The Bobby Bones Show", "The Bobby Bones Show"),
    ("The Mel Robbins Podcast", "The Mel Robbins Podcast"),
    ("Raiders Of The Lost Podcast", "Raiders Of The Lost Podcast"),
    ("NFL Daily with Gregg Rosenthal", "NFL Daily with Gregg Rosenthal"),
    ("Snapped: Women Who Murder", "Snapped"),
    ("iHeartRadio 24/7 News: The Latest", "iHeartRadio 24/7 News: The Latest"),
    ("The Glenn Beck Program", "The Glenn Beck Program"),
    ("The Dan Bongino Show", "The Dan Bongino Show"),
    ("Armstrong & Getty On Demand", "Armstrong & Getty On Demand"),
    ("The Steve Harvey Morning Show", "The Steve Harvey Morning Show"),
    ("The Jesse Kelly Show", "The Jesse Kelly Show"),
    ("DISGRACELAND", "DISGRACELAND"),
    ("The Best of Coast to Coast AM", "The Best of Coast to Coast AM"),
    ("20/20", "20/20"),
    ("The Ben Shapiro Show", "The Ben Shapiro Show"),
    ("The Megyn Kelly Show", "The Megyn Kelly Show"),
    ("Elvis Duran and the Morning Show ON DEMAND", "Elvis Duran and the Morning Show ON DEMAND"),
    ("48 Hours", "48 Hours"),
    ("The Clifford Show", "The Clifford Show"),
    ("Morbid", "Morbid"),
    ("Delivering Happiness with Nick Turturro", "Delivering Happiness with Nick Turturro"),
    ("Lively Lewis Stories", "Lively Lewis Stories"),
    ("Eating, Interrupted", "Eating, Interrupted"),
    ("The Tucker Carlson Show", "The Tucker Carlson Show"),
    ("The Michael Berry Show", "The Michael Berry Show"),
    ("KSR", "Kentucky Sports Radio"),
    ("War of the Roses - To Catch a Cheater - The Jubal Show", "War of the Roses - To Catch a Cheater - The Jubal Show"),
    ("New Heights with Jason & Travis Kelce", "New Heights with Jason & Travis Kelce"),
    ("The Sean Hannity Show", "The Sean Hannity Show"),
    ("Up First from NPR", "Up First from NPR"),
    ("Crime Stories with Nancy Grace", "Crime Stories with Nancy Grace"),
    ("Strawberry Letter", "Strawberry Letter"),
    ("Bible in a Year with Jack Graham", "Bible in a Year with Jack Graham"),
    ("Ice-T's Daily Game", "Ice-T's Daily Game"),
    ("Mark Levin Podcast", "The Mark Levin Podcast"),
    ("The Dan Patrick Show", "The Dan Patrick Show"),
    ("Joy 101 with Hoda Kotb", "Joy 101 with Hoda Kotb"),
    ("The Happiness Lab with Dr. Laurie Santos", "The Happiness Lab with Dr. Laurie Santos"),
    ("Elliot In The Morning", "Elliot In The Morning"),
    ("The Shawn Ryan Show", "The Shawn Ryan Show"),
    ("The Ramsey Show", "The Ramsey Show"),
    ("NPR News Now", "NPR News Now"),
    ("Johnjay & Rich On Demand", "Johnjay & Rich On Demand"),
    ("UnderGround Zero: 9/11 & The Mob | Starring Michael Imperioli & Steve Schirripa", "UnderGround Zero: 9/11 & The Mob"),
    ("Fudd Around And Find Out", "Fudd Around And Find Out"),
    ("Park Predators", "Park Predators"),
    ("The Power Trip", "The Power Trip"),
    ("The Mark Belling Podcast", "The Mark Belling Podcast"),
    ("MrBallen Podcast: Strange, Dark & Mysterious Stories", "MrBallen Podcast: Strange, Dark & Mysterious Stories"),
    ("Rover's Morning Glory", "Rover's Morning Glory"),
    ("The Survivor Files with Elizabeth Smart", "The Survivor Files with Elizabeth Smart"),
    ("The Woody Show", "The Woody Show"),
    ("Life Will Be the Death of Me with Chelsea Handler", "Life Will Be the Death of Me with Chelsea Handler"),
    ("The Daily", "The Daily"),
    ("Daily Meditation Podcast", "Daily Meditation Podcast"),
    ("The Mark Simone Show", "The Mark Simone Show"),
    ("Bill O’Reilly’s No Spin News and Analysis", "Bill O'Reilly's No Spin News and Analysis"),
    ("Behind the Bastards", "Behind the Bastards"),
    ("Wait Wait... Don't Tell Me!", "Wait Wait... Don't Tell Me!"),
    ("The Girlfriends: Spotlight", "The Girlfriends: Spotlight"),
    ("Bobby Bones Presents: The BobbyCast", "Bobby Bones Presents: The BobbyCast"),
    ("Stuff You Missed in History Class", "Stuff You Missed in History Class"),
    ("The John Kobylt Show", "The John Kobylt Show"),
    ("The Jubal Show ON DEMAND", "The Jubal Show ON DEMAND"),
    ("Artists on Artists on Artists on Artists", "Artists on Artists on Artists on Artists"),
    ("Burden of Guilt", "Burden of Guilt"),
    ("The Deck", "The Deck"),
    ("Gary and Shannon", "Gary and Shannon"),
    ("Good Hang with Amy Poehler", "Good Hang with Amy Poehler"),
    ("The Charlie Kirk Show", "The Charlie Kirk Show"),
    ("Math & Magic: Stories from the Frontiers of Marketing with Bob Pittman", "Math & Magic: Stories from the Frontiers of Marketing with Bob Pittman"),
    ("The Ron Burgundy Podcast", "The Ron Burgundy Podcast"),
    ("Our American Stories", "Our American Stories"),
    ("Two Guys, Five Rings: Matt, Bowen & The Olympics", "Two Guys, Five Rings: Matt, Bowen & The Olympics"),
    ("Joel Osteen Podcast", "Joel Osteen Podcast"),
    ("This Past Weekend w/ Theo Von", "This Past Weekend w/ Theo Von"),
    ("QUESTION EVERYTHING", "QUESTION EVERYTHING"),
    ("True Crime with Kendall Rae", "True Crime with Kendall Rae"),
    ("Story Pirates", "Story Pirates"),
    ("Paul Allen", "Paul Allen"),
    ("Bill Cunningham", "Bill Cunningham"),
    ("The Way I Heard It with Mike Rowe", "The Way I Heard It with Mike Rowe"),
    ("The Matt Walsh Show", "The Matt Walsh Show"),
    ("Cold Case Files", "Cold Case Files"),
]

EDISON_TOP_50 = [
    ("The Joe Rogan Experience", "The Joe Rogan Experience"),
    ("Crime Junkie", "Crime Junkie"),
    ("The Daily", "The Daily"),
    ("Call Her Daddy", "Call Her Daddy"),
    ("SmartLess", "SmartLess"),
    ("New Heights with Jason & Travis Kelce", "New Heights with Jason & Travis Kelce"),
    ("This Past Weekend w/ Theo Von", "This Past Weekend w/ Theo Von"),
    ("Dateline NBC", "Dateline NBC"),
    ("Rotten Mango", "Rotten Mango"),
    ("The Breakfast Club", "The Breakfast Club"),
    ("MrBallen Podcast: Strange, Dark & Mysterious Stories", "MrBallen Podcast: Strange, Dark & Mysterious Stories"),
    ("Morbid", "Morbid"),
    ("Huberman Lab", "Huberman Lab"),
    ("Bad Friends", "Bad Friends"),
    ("Stuff You Should Know", "Stuff You Should Know"),
    ("The Diary Of A CEO with Steven Bartlett", "The Diary Of A CEO with Steven Bartlett"),
    ("Dumb Blonde", "Dumb Blonde"),
    ("Good Hang with Amy Poehler", "Good Hang with Amy Poehler"),
    ("Conan O'Brien Needs A Friend", "Conan O'Brien Needs A Friend"),
    ("The MeidasTouch Podcast", "The MeidasTouch Podcast"),
    ("This American Life", "This American Life"),
    ("The Pat McAfee Show", "The Pat McAfee Show"),
    ("Pardon My Take", "Pardon My Take"),
    ("Kill Tony", "Kill Tony"),
    ("The Mel Robbins Podcast", "The Mel Robbins Podcast"),
    ("Pod Save America", "Pod Save America"),
    ("The Ramsey Show", "The Ramsey Show"),
    ("Up First from NPR", "Up First from NPR"),
    ("The Bill Simmons Podcast", "The Bill Simmons Podcast"),
    ("Murder, Mystery & Makeup", "Murder, Mystery & Makeup"),
    ("Radiolab", "Radiolab"),
    ("Wait Wait... Don't Tell Me!", "Wait Wait... Don't Tell Me!"),
    ("Club Shay Shay", "Club Shay Shay"),
    ("My Favorite Murder", "My Favorite Murder"),
    ("The Shawn Ryan Show", "The Shawn Ryan Show"),
    ("StarTalk Radio", "StarTalk Radio"),
    ("Nightcap", "Nightcap"),
    ("Candace", "Candace"),
    ("Club 520", "Club 520"),
    ("48 Hours", "48 Hours"),
    ("The Ben Shapiro Show", "The Ben Shapiro Show"),
    ("Distractible", "Distractible"),
    ("The Stephen A. Smith Show/Straight Shooter", "Straight Shooter with Stephen A. Smith"),
    ("Hang Out with Sean Hannity", "Hang Out with Sean Hannity"),
    ("The Joe Budden Podcast", "The Joe Budden Podcast"),
    ("No Jumper", "No Jumper"),
    ("Smosh Reads Reddit Stories", "Smosh Reads Reddit Stories"),
    ("TED Talks Daily", "TED Talks Daily"),
    ("Impaulsive with Logan Paul", "Impaulsive with Logan Paul"),
    ("Planet Money", "Planet Money"),
]

PODTRAC_TOP_20 = [
    ("The Daily", "The Daily"),
    ("Crime Junkie", "Crime Junkie"),
    ("NPR News Now", "NPR News Now"),
    ("Up First from NPR", "Up First from NPR"),
    ("Dateline NBC", "Dateline NBC"),
    ("Pod Save America", "Pod Save America"),
    ("Fox News Hourly Update", "Fox News Hourly Update"),
    ("Pardon My Take", "Pardon My Take"),
    ("The Ben Shapiro Show", "The Ben Shapiro Show"),
    ("This American Life", "This American Life"),
    ("Stuff You Should Know", "Stuff You Should Know"),
    ("The Ezra Klein Show", "The Ezra Klein Show"),
    ("The NPR Politics Podcast", "The NPR Politics Podcast"),
    ("Today, Explained", "Today, Explained"),
    ("48 Hours", "48 Hours"),
    ("My Favorite Murder with Karen Kilgariff and Georgia Hardstark", "My Favorite Murder"),
    ("Fresh Air", "Fresh Air"),
    ("The Dan Bongino Show", "The Dan Bongino Show"),
    ("Wait Wait... Don't Tell Me!", "Wait Wait... Don't Tell Me!"),
    ("The Shawn Ryan Show", "The Shawn Ryan Show"),
]

APPLE_US_2025_SHOWS = [
    {
        "id": "apple-us-top-shows-2025",
        "title": "2025 Top Shows",
        "entries": [
            ("The Joe Rogan Experience", "The Joe Rogan Experience"),
            ("The Daily", "The Daily"),
            ("The Mel Robbins Podcast", "The Mel Robbins Podcast"),
            ("Crime Junkie", "Crime Junkie"),
            ("Dateline NBC", "Dateline NBC"),
            ("SmartLess", "SmartLess"),
            ("Call Her Daddy", "Call Her Daddy"),
            ("This American Life", "This American Life"),
            ("Huberman Lab", "Huberman Lab"),
            ("The Ezra Klein Show", "The Ezra Klein Show"),
        ],
    },
    {
        "id": "apple-us-new-2025",
        "title": "2025 Top New Shows",
        "entries": [
            ("Good Hang with Amy Poehler", "Good Hang with Amy Poehler"),
            ("Not Gonna Lie with Kylie Kelce", "Not Gonna Lie with Kylie Kelce"),
            ("Deadly Mirage", "Deadly Mirage"),
            ("Blink | Jake Haendel’s Story", "Blink | Jake Haendel’s Story"),
            ("Murder in the Moonlight", "Murder in the Moonlight"),
            ("Devil in the Desert", "Devil in the Desert"),
            ("What Happened to Holly Bobo?", "What Happened to Holly Bobo?"),
            ("Cold Blooded: Mystery in Alaska", "Cold Blooded: Mystery in Alaska"),
            ("Unicorn Girl", "Unicorn Girl"),
            ("The Best People with Nicolle Wallace", "The Best People with Nicolle Wallace"),
        ],
    },
    {
        "id": "apple-us-series-2025",
        "title": "2025 Top Series",
        "entries": [
            ("The Telepathy Tapes", "The Telepathy Tapes"),
            ("The Binge Cases", "The Binge Cases"),
            ("Deadly Mirage", "Deadly Mirage"),
            ("Blink | Jake Haendel’s Story", "Blink | Jake Haendel’s Story"),
            ("Dateline Originals", "Dateline Originals"),
            ("Murder in the Moonlight", "Murder in the Moonlight"),
            ("Serial", "Serial"),
            ("THREE", "THREE"),
            ("Devil in the Desert", "Devil in the Desert"),
            ("CounterClock", "CounterClock"),
        ],
    },
    {
        "id": "apple-us-shared-2025",
        "title": "2025 Most Shared Shows",
        "entries": [
            ("The Telepathy Tapes", "The Telepathy Tapes"),
            ("The Mel Robbins Podcast", "The Mel Robbins Podcast"),
            ("Sold a Story", "Sold a Story"),
            ("Blink | Jake Haendel’s Story", "Blink | Jake Haendel’s Story"),
            ("The Bible in a Year (with Fr. Mike Schmitz)", "The Bible in a Year (with Fr. Mike Schmitz)"),
            ("The Daily", "The Daily"),
            ("Huberman Lab", "Huberman Lab"),
            ("The Bible Recap", "The Bible Recap"),
            ("Scamanda", "Scamanda"),
            ("The Ezra Klein Show", "The Ezra Klein Show"),
        ],
    },
    {
        "id": "apple-us-followed-2025",
        "title": "2025 Most Followed Shows",
        "entries": [
            ("The Mel Robbins Podcast", "The Mel Robbins Podcast"),
            ("The Joe Rogan Experience", "The Joe Rogan Experience"),
            ("Good Hang with Amy Poehler", "Good Hang with Amy Poehler"),
            ("The Charlie Kirk Show", "The Charlie Kirk Show"),
            ("Not Gonna Lie with Kylie Kelce", "Not Gonna Lie with Kylie Kelce"),
            ("The Telepathy Tapes", "The Telepathy Tapes"),
            ("The MeidasTouch Podcast", "The MeidasTouch Podcast"),
            ("The Shawn Ryan Show", "The Shawn Ryan Show"),
            ("Call Her Daddy", "Call Her Daddy"),
            ("The Daily", "The Daily"),
        ],
    },
    {
        "id": "apple-us-subscriber-2025",
        "title": "2025 Top Subscriber Shows",
        "entries": [
            ("The Daily", "The Daily"),
            ("Apple News+ Narrated", "Apple News+ Narrated"),
            ("The Ezra Klein Show", "The Ezra Klein Show"),
            ("Unicorn Girl", "Unicorn Girl"),
            ("Morbid", "Morbid"),
            ("Extrasensory", "Extrasensory"),
            ("Dateline NBC", "Dateline NBC"),
            ("Scamtown", "Scamtown"),
            ("Big Time", "Big Time"),
            ("The New York Times Narrated", "The New York Times Narrated"),
        ],
    },
]

APPLE_US_2025_EPISODES = [
    {
        "id": "apple-us-episodes-2025",
        "title": "2025 Top Episodes",
        "entries": [
            ("“Unveiling the Hidden World of Telepathic Communication in a Silenced Community”", "The Telepathy Tapes"),
            ("“MURDERED: The Feeney Family”", "Crime Junkie"),
            ("“The Taylor Swift Episode”", "New Heights with Jason & Travis Kelce"),
            ("“#2223 - Elon Musk”", "The Joe Rogan Experience"),
            ("“Trump, Again”", "The Daily"),
            ("“Blink”", "Blink | Jake Haendel’s Story"),
            ("“Death in the High Desert”", "Deadly Mirage"),
            ("“Amy Poehler”", "SmartLess"),
            ("“Tina Fey”", "Good Hang with Amy Poehler"),
            ("“In Cold Blood”", "Murder in the Moonlight"),
        ],
    },
    {
        "id": "apple-us-shared-episodes-2025",
        "title": "2025 Most Shared Episodes",
        "entries": [
            ("“The Body Reset: How Women Should Eat & Exercise for Health, Fat Loss, & Energy”", "The Mel Robbins Podcast"),
            ("“Unveiling the Hidden World of Telepathic Communication in a Silenced Community”", "The Telepathy Tapes"),
            ("“Don’t Believe Him”", "The Ezra Klein Show"),
            ("“#163 Gary Brecka - Biohacking Secrets to Longevity, Aging Myths and the Science of Nutrition”", "The Shawn Ryan Show"),
            ("“Women’s sexual health, menopause, and hormone replacement therapy (HRT) | Rachel Rubin, M.D.”", "The Peter Attia Drive"),
            ("“#2294 - Dr. Suzanne Humphries”", "The Joe Rogan Experience"),
            ("“Trump Won. What Now? with Heather Cox Richardson”", "The Weekly Show with Jon Stewart"),
            ("“The Secret Power of Siblings”", "The Daily"),
            ("“Mel Robbins: How to Use the ‘Let Them Theory’ (A Life Changing Mindset Hack That 15 Million People Can’t Stop Talking About)”", "On Purpose with Jay Shetty"),
            ("“Mary Claire Haver (on menopause)”", "Armchair Expert with Dax Shepard"),
        ],
    },
]

APPLE_US_2025_CHANNELS = [
    "SiriusXM Podcasts",
    "Wondery",
    "iHeartPodcasts",
    "The New York Times",
    "audiochuck",
    "Dateline NBC",
    "Dear Media",
    "Cumulus Podcast Network",
    "Audacy",
    "Vox Media Podcast Network",
]

APPLE_CN_2026_CHANNELS = [
    "JustPod品牌播客",
    "声动活泼",
    "凹凸宇宙",
    "有知有行",
    "心理解码",
    "史话天下",
    "纵横四海",
    "要听WhatYouHear",
    "喜马拉雅",
    "看理想精选",
]

# 27 jury categories + 1 public-voted Listeners' Choice.
BRITISH_JURY = [
    ("Best Arts & Culture Podcast · Legend: The Bruce Springsteen Story", "Legend: The Bruce Springsteen Story"),
    ("Best Business Podcast · The Factory Next Door", "The Factory Next Door"),
    ("Best Comedy Podcast · When The Cops Say No, We Say Yes", "When The Cops Say No, We Say Yes"),
    ("Best Daily Podcast · The Intelligence", "The Intelligence"),
    ("Best Documentary Podcast · The Birth Keepers", "The Birth Keepers"),
    ("Best Education Podcast · Talking Rubbish", "Talking Rubbish"),
    ("Best Entertainment Podcast · NewlyParents", "NewlyParents"),
    ("Best Factual Podcast · Hold or Fold", "Hold or Fold"),
    ("Best Fiction Podcast · Project Bläckfisk", "Project Bläckfisk"),
    ("Best Food & Drink Podcast · Bottoms Up! with Alan Carr and Lee Peart", "Bottoms Up! with Alan Carr and Lee Peart"),
    ("Best Health & Wellbeing Podcast · Pete Wicks' Man Made", "Pete Wicks' Man Made"),
    ("Best History Podcast · The House at Number 48", "The House at Number 48"),
    ("Best Impact Podcast · SEND in the Spotlight", "SEND in the Spotlight"),
    ("Best Interview Podcast · Pete Wicks' Man Made", "Pete Wicks' Man Made"),
    ("Best Kids Podcast · Audiomoves in Space", "Audiomoves in Space"),
    ("Best Lifestyle Podcast · Get Birding", "Get Birding"),
    ("Best New Podcast · Do I Detect A Problem?", "Do I Detect A Problem?"),
    ("Best News, Politics & Current Affairs Podcast · The Wargame", "The Wargame"),
    ("Best Parenting Podcast · ADHD Women's Wellbeing Podcast", "ADHD Women's Wellbeing Podcast"),
    ("Best Sex & Relationships Podcast · Atonement: The John Paulk Story", "Atonement: The John Paulk Story"),
    ("Best Sport Podcast · That Peter Crouch Podcast", "That Peter Crouch Podcast"),
    ("Best True Crime Podcast · Coining It", "Coining It"),
    ("Best Video Innovation · Get Birding", "Get Birding"),
    ("Best Welsh Language Podcast · Hanes Mawr Cymru", "Hanes Mawr Cymru"),
    ("Editors' Choice: Specialist · The Dementia Perspective", "The Dementia Perspective"),
    ("Spotlight Award · Dish from Waitrose", "Dish from Waitrose"),
    ("Podcast of the Year · Hold or Fold", "Hold or Fold"),
]

BRITISH_LISTENERS_CHOICE = ("Listeners' Choice powered by Spotify · Hard Launch with Dan & Phil", "Hard Launch with Dan & Phil")

# Manual aliases / names when Apple's title differs from the chart title.
SHOW_SPECS = {
    "Kentucky Sports Radio": {"aliases": ["KSR"]},
    "UnderGround Zero: 9/11 & The Mob": {"aliases": ["UnderGround Zero: 9/11 & The Mob | Starring Michael Imperioli & Steve Schirripa"]},
    "The Mark Levin Podcast": {"aliases": ["Mark Levin Podcast"]},
    "Bill O'Reilly's No Spin News and Analysis": {"aliases": ["Bill O’Reilly’s No Spin News and Analysis"]},
    "The Girlfriends: Spotlight": {"aliases": ["The Girlfriends"], "query": "The Girlfriends: Spotlight"},
    "StarTalk Radio": {"aliases": ["Startalk Radio", "StarTalk with Neil deGrasse Tyson"], "query": "StarTalk Radio"},
    "Straight Shooter with Stephen A. Smith": {"aliases": ["Straight Shooter with Stephen A.", "The Stephen A. Smith Show/Straight Shooter"], "query": "Straight Shooter with Stephen A. Smith"},
    "Nightcap": {"aliases": ["Nightcap with Unc and Stuckey"], "query": "Nightcap with Unc and Stuckey"},
    "Candace": {"aliases": ["Candace Owens Podcast"], "query": "Candace Owens"},
    "Club 520": {"aliases": ["Club 520 Podcast"], "query": "Club 520 Podcast"},
    "Murder, Mystery & Makeup": {"aliases": ["Murder, Mystery & Makeup with Bailey Sarian"], "query": "Murder, Mystery & Makeup"},
    "Impaulsive with Logan Paul": {"aliases": ["IMPAULSIVE"], "query": "IMPAULSIVE"},
    "Kill Tony": {"aliases": ["KILL TONY"], "query": "Kill Tony"},
    "Bad Friends": {"query": "Bad Friends"},
    "The Intelligence": {"apple_id": 1449631195, "query": "The Intelligence from The Economist"},
    "Raiders Of The Lost Podcast": {"apple_id": 1519147221, "query": "Raiders Of The Lost Podcast"},
    "Kentucky Sports Radio": {"apple_id": 1251078708, "aliases": ["KSR"]},
    "ADHD Women's Wellbeing Podcast": {"apple_id": 1605386171},
    "Pete Wicks' Man Made": {"aliases": ["Pete Wicks’ Man Made", "Man Made with Pete Wicks"], "query": "Pete Wicks Man Made"},
    "Do I Detect A Problem?": {"aliases": ["Do I detect a problem?"], "query": "Do I detect a problem"},
    "Dish from Waitrose": {"aliases": ["Dish from Waitrose with Nick Grimshaw & Angela Hartnett", "Dish"], "query": "Dish from Waitrose"},
    "Project Bläckfisk": {"aliases": ["Project Blackfisk"], "query": "Project Blackfisk"},
    "Hard Launch with Dan & Phil": {"query": "Hard Launch Dan Phil"},
    "Today, Explained": {"query": "Today Explained"},
    "The NPR Politics Podcast": {"aliases": ["NPR Politics Podcast"], "query": "NPR Politics Podcast"},
    "Fresh Air": {"query": "Fresh Air"},
    "Hanes Mawr Cymru": {"query": "Hanes Mawr Cymru"},
    "Audiomoves in Space": {"query": "Audiomoves in Space"},
    "The Wargame": {"query": "The Wargame"},
    "The House at Number 48": {"query": "The House at Number 48"},
    "Footballs": {"unresolved": True},
}

NEW_LISTS_2026 = ["iheart-top-2026", "apple-cn-channels-2026", "edison-top50-2026-q3", "podtrac-us-2026-11", "goldenglobes-2026", "britishpodcastawards-2026"]
NEW_LISTS_2025 = [x["id"] for x in APPLE_US_2025_SHOWS] + [x["id"] for x in APPLE_US_2025_EPISODES] + ["apple-us-channels-2025"]


def norm(s: str) -> str:
    s = unicodedata.normalize("NFKC", s).lower().replace("&", "and")
    return re.sub(r"[^0-9a-z\u4e00-\u9fff]+", "", s)


def query_variants(name: str) -> list[str]:
    out = [name]
    for sep in [" | ", "｜", "：", ":", " - ", " – ", "…", "...", " (with ", "/"]:
        if sep in name:
            head = name.split(sep, 1)[0].strip()
            if len(norm(head)) >= 2:
                out.append(head)
                break
    out.append(name.replace("’", "'").replace("“", "").replace("”", ""))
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
    cache_key = f"extra27|{key}"
    rec = cache.get(cache_key)
    if rec:
        return dict(rec)
    if spec.get("apple_id"):
        for country in ["us", "gb"]:
            try:
                url = "https://itunes.apple.com/lookup?" + urllib.parse.urlencode(
                    {"id": spec["apple_id"], "entity": "podcast", "country": country}
                )
                results = request_json(url).get("results", [])
                hit = next((r for r in results if r.get("collectionId") == spec["apple_id"]), None)
            except Exception:  # noqa: BLE001
                hit = None
            if hit:
                rec = record_from_apple(hit, f"lookup:{country}:{spec['apple_id']}")
                cache[cache_key] = rec
                return dict(rec)
    if spec.get("unresolved"):
        rec = record_from_apple(None, "unresolved")
        cache[cache_key] = rec
        return dict(rec)
    names = [key] + list(spec.get("aliases", [])) + entry_names
    terms = []
    if spec.get("query"):
        terms.append(spec["query"])
    terms.extend(query_variants(key))
    hit = None
    note = "unresolved"
    seen = set()
    for term in terms[:3]:
        if term in seen:
            continue
        seen.add(term)
        for country in ["us", "gb", "ca", "au"]:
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


def make_section(rows: list[tuple[int | None, str, str]], show_ids: dict[str, str], name: str, title: str, ranked: bool):
    return {
        "name": name,
        "title": title,
        "ranked": ranked,
        "entries": [
            {"rank": i if ranked else rank, "name": listed, "showId": show_ids[key]}
            for i, (rank, listed, key) in enumerate(rows, start=1)
        ],
    }


def make_show_list(lid: str, outlet: str, year: int, title: str, url: str, language: str, entries: list[tuple], show_ids: dict[str, str], *, ranked: bool, source_type: str, completeness: str = "complete", coverage_total: int | None = None, note: str = "", extra_sections=None, subject: str | None = None):
    rows = [(i if ranked else None, listed, key) for i, (listed, key) in enumerate(entries, start=1)]
    sections = [make_section(rows, show_ids, "overall", "", ranked)]
    total = len(rows)
    for sec in extra_sections or []:
        sec_rows = [(None, listed, key) for listed, key in sec["entries"]]
        sections.append(make_section(sec_rows, show_ids, sec["name"], sec["title"], False))
        total += len(sec_rows)
    obj = {
        "id": lid,
        "outlet": outlet,
        "year": year,
        "title": title,
        "url": url,
        "language": language,
    }
    if subject and subject != "show":
        obj["subject"] = subject
    obj.update({
        "kind": "ranked" if ranked else "unranked",
        "sourceType": source_type,
        "completeness": completeness,
        "coverage": {"collected": total, "total": coverage_total or total},
        "note": note,
        "sections": sections,
    })
    return obj


def make_non_show_list(lid: str, outlet: str, year: int, title: str, url: str, subject: str, names: list[str], source_type: str = "platform_chart"):
    entries = [
        {"rank": i, "name": name, "subtitle": "", "showId": ""}
        for i, name in enumerate(names, start=1)
    ]
    return {
        "id": lid,
        "outlet": outlet,
        "year": year,
        "title": title,
        "url": url,
        "language": "zh" if "中国" in outlet else "en",
        "subject": subject,
        "kind": "ranked",
        "sourceType": source_type,
        "completeness": "complete",
        "coverage": {"collected": len(entries), "total": len(entries)},
        "note": "",
        "sections": [{"name": "overall", "title": "", "ranked": True, "entries": entries}],
    }


def make_episode_list(meta: dict, outlet: str, year: int, url: str):
    entries = [
        {"rank": i, "name": title, "subtitle": show, "showId": ""}
        for i, (title, show) in enumerate(meta["entries"], start=1)
    ]
    return {
        "id": meta["id"],
        "outlet": outlet,
        "year": year,
        "title": meta["title"],
        "url": url,
        "language": "en",
        "subject": "episode",
        "kind": "ranked",
        "sourceType": "platform_chart",
        "completeness": "complete",
        "coverage": {"collected": len(entries), "total": len(entries)},
        "note": "",
        "sections": [{"name": "overall", "title": "", "ranked": True, "entries": entries}],
    }


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()

    assert len(IHEART_TOP_100) == 100, len(IHEART_TOP_100)
    assert len(EDISON_TOP_50) == 50, len(EDISON_TOP_50)
    assert len(PODTRAC_TOP_20) == 20, len(PODTRAC_TOP_20)

    data = json.loads(OUT.read_text(encoding="utf-8"))
    cache = json.loads(CACHE.read_text(encoding="utf-8")) if CACHE.exists() else {}

    old_lists = [l for l in data["lists"] if l.get("id") not in set(NEW_LISTS_2026 + NEW_LISTS_2025)]
    shows = {s["id"]: s for s in data["shows"]}
    by_norm: dict[str, dict] = {}
    for s in shows.values():
        by_norm.setdefault(norm(s["name"]), s)
        for a in s.get("aliases", []):
            by_norm.setdefault(norm(a), s)

    # Collect all (listed name, show key) pairs from new show lists.
    all_show_rows: list[list[tuple[str, str]]] = [
        IHEART_TOP_100,
        EDISON_TOP_50,
        PODTRAC_TOP_20,
        *[x["entries"] for x in APPLE_US_2025_SHOWS],
        BRITISH_JURY,
        [BRITISH_LISTENERS_CHOICE],
    ]
    entry_names: dict[str, list[str]] = {}
    for rows in all_show_rows:
        for listed, key in rows:
            entry_names.setdefault(key, [])
            if listed not in entry_names[key]:
                entry_names[key].append(listed)

    show_ids: dict[str, str] = {}
    pending: list[tuple[str, list[str]]] = []
    existing_for_key: dict[str, dict] = {}
    force_refresh = {"The Intelligence", "Raiders Of The Lost Podcast", "Kentucky Sports Radio", "ADHD Women's Wellbeing Podcast"}
    for key, names in entry_names.items():
        existing = None
        for n in [key] + names:
            existing = by_norm.get(norm(n))
            if existing:
                break
        if existing and key not in force_refresh:
            show_ids[key] = existing["id"]
        else:
            pending.append((key, names))
            if existing:
                existing_for_key[key] = existing

    print(f"resolving {len(pending)} new shows (cache {len(cache)})...")
    taken = set(shows.keys())
    new_shows: list[dict] = []
    with concurrent.futures.ThreadPoolExecutor(max_workers=4) as ex:
        futs = {ex.submit(resolve_show, key, names, cache): key for key, names in pending}
        for fut in concurrent.futures.as_completed(futs):
            key = futs[fut]
            rec = fut.result()
            existing = existing_for_key.get(key)
            sid = existing["id"] if existing else slug_id(key, taken)
            show_ids[key] = sid
            aliases = list((existing or {}).get("aliases", []))
            for n in list(SHOW_SPECS.get(key, {}).get("aliases", [])) + list(entry_names[key]):
                if n != key and n not in aliases:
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
            print(f"  {key}: {record['resolution']} | {rec.get('appleName') or '-'} | {'feed' if ok else 'NO FEED'} | art={'yes' if rec.get('artwork') else 'no'}")

    new_lists: list[dict] = []

    # iHeart Top 100 (replaces the partial 31-entry placeholder).
    new_lists.append(make_show_list(
        "iheart-top-2026", "iHeartRadio", 2026, "Top Podcasts of 2026",
        "https://www.iheart.com/charts/top-podcasts-of-the-year/top-podcasts-of-2026/",
        "en", IHEART_TOP_100, show_ids, ranked=True, source_type="platform_chart",
        note="iHeartRadio 平台内 2026 年收听量 Top 100，按 iHeartRadio 听众的收听情况排名，不代表全行业总收听量。",
    ))

    # Apple Podcasts China 2026 Top Channels.
    new_lists.append({
        **make_non_show_list(
            "apple-cn-channels-2026", "Apple Podcasts 中国区", 2026, "2026 年度热门频道",
            APPLE_CN_2026, "channel", APPLE_CN_2026_CHANNELS,
        ),
    })
    new_lists[-1]["note"] = "Apple 播客 2026 年中国区年度热门频道榜；整理自声湃对 Apple 中国区官方榜单的完整记录。"

    # Edison Research Q3 2026 Top 50 (audience reach).
    new_lists.append(make_show_list(
        "edison-top50-2026-q3", "Edison Research at SSRS", 2026, "Top 50 Podcasts in the U.S. — Q3 2026",
        EDISON_URL, "en", EDISON_TOP_50, show_ids, ranked=True, source_type="audience_metric",
        note="Edison Podcast Metrics 2026 年 Q3 美国 Top 50；基于 5,223 名 13 岁以上每周播客消费者的调查，按受众覆盖率排名，非下载量或单一平台榜。",
    ))

    # Podtrac November 2026 Top 20 (unique US monthly audience).
    new_lists.append(make_show_list(
        "podtrac-us-2026-11", "Podtrac", 2026, "Top U.S. Podcasts — November 2026",
        PODTRAC_URL, "en", PODTRAC_TOP_20, show_ids, ranked=True, source_type="audience_metric",
        note="Podtrac 2026 年 11 月美国月度独立受众规模 Top 20；仅统计完整参与 Podtrac 测量的节目，不覆盖所有播客。",
    ))

    # Golden Globes 2026 Best Podcast.
    new_lists.append(make_show_list(
        "goldenglobes-2026", "Golden Globes", 2026, "2026 Golden Globes — Best Podcast",
        GOLDEN_GLOBES_URL, "en", [("Best Podcast · Good Hang with Amy Poehler", "Good Hang with Amy Poehler")],
        show_ids, ranked=False, source_type="industry_award",
        note="首届 Golden Globes Best Podcast 获奖节目。提名：Armchair Expert with Dax Shepard、Call Her Daddy、SmartLess、The Mel Robbins Podcast、Up First；仅收录获奖节目。",
    ))

    # British Podcast Awards 2026: 27 jury winners + 1 listeners' choice.
    new_lists.append(make_show_list(
        "britishpodcastawards-2026", "British Podcast Awards", 2026, "British Podcast Awards 2026 Winners",
        BRITISH_PODCAST_AWARDS_URL, "en", BRITISH_JURY, show_ids, ranked=False, source_type="industry_award",
        completeness="partial", coverage_total=31,
        note="第 10 届英国播客奖，共 31 个奖项类别；收录 28 个节目类奖项（27 项评审奖 + 1 项听众选择奖），未收录 Best Host(s)、Best Network / Publisher、Rising Star 三项非节目类奖项。",
        extra_sections=[{"name": "listeners_choice", "title": "听众选择", "entries": [BRITISH_LISTENERS_CHOICE]}],
    ))

    # Apple Podcasts US 2025 charts.
    for meta in APPLE_US_2025_SHOWS:
        new_lists.append(make_show_list(
            meta["id"], "Apple Podcasts 美国", 2025, meta["title"], APPLE_2025, "en",
            meta["entries"], show_ids, ranked=True, source_type="platform_chart",
            note="Apple 官方 2025 年美国区年度榜单。",
        ))
    for meta in APPLE_US_2025_EPISODES:
        lst = make_episode_list(meta, "Apple Podcasts 美国", 2025, APPLE_2025)
        lst["note"] = "Apple 官方 2025 年美国区年度榜单。"
        new_lists.append(lst)
    new_lists.append(make_non_show_list(
        "apple-us-channels-2025", "Apple Podcasts 美国", 2025, "2025 Top Channels",
        APPLE_2025, "channel", APPLE_US_2025_CHANNELS,
    ))
    new_lists[-1]["note"] = "Apple 官方 2025 年美国区年度榜单。"

    # Insert new 2026 lists before the first 2026 list, and new 2025 lists before the first 2025 list.
    lists_2026 = [l for l in new_lists if l["year"] == 2026]
    lists_2025 = [l for l in new_lists if l["year"] == 2025]
    result: list[dict] = []
    inserted_2026 = inserted_2025 = False
    for l in old_lists:
        if not inserted_2026 and l.get("year") == 2026:
            result.extend(lists_2026)
            inserted_2026 = True
        if not inserted_2025 and l.get("year") == 2025:
            result.extend(lists_2025)
            inserted_2025 = True
        result.append(l)
    if not inserted_2026:
        result.extend(lists_2026)
    if not inserted_2025:
        result.extend(lists_2025)

    data["lists"] = result
    data["shows"] = list(shows.values()) + sorted(new_shows, key=lambda s: s["name"].lower())
    data["generatedAt"] = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")

    unresolved = [s["name"] for s in data["shows"] if not (s.get("feedUrl") or "").startswith(("http://", "https://"))]
    print(
        f"lists={len(data['lists'])} entries={sum(l['coverage']['collected'] for l in data['lists'])} "
        f"shows={len(data['shows'])} unresolved={len(unresolved)} new_shows={len(new_shows)}"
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