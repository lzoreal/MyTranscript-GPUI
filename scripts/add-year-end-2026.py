#!/usr/bin/env python3
"""Append the verified 2026 year-end podcast lists to data/year-end-lists.json.

The original builder needs the local `核心榜单清洗结果.json`, which is not kept in the
repository. This script is the incremental, reproducible replacement for the 2026
edition: it keeps the existing 2022-2025 archive untouched, merges the 2026 lists,
resolves Apple Podcasts metadata (or explicit lookup ids / publisher feeds), and
writes the same schema back with a fresh `generatedAt`.

Usage:
    python scripts/add-year-end-2026.py
    python scripts/add-year-end-2026.py --dry-run
"""
from __future__ import annotations

import argparse
import concurrent.futures
import hashlib
import json
import os
import re
import sys
import time
import unicodedata
import urllib.error
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OUT = Path(os.environ.get("MYT_YEAR_END_OUT", ROOT / "data" / "year-end-lists.json"))
CACHE = Path(os.environ.get("MYT_YEAR_END_CACHE", ROOT / "year_end_apple_cache.json"))

# ---------------------------------------------------------------------------
# 2026 lists (verified 2026-12-25)
# Each entry is (name_as_listed, canonical_show_key).
# ---------------------------------------------------------------------------
LISTS = [
    {
        "id": "podcastreview-2026",
        "outlet": "Podcast Review",
        "year": 2026,
        "title": "The 10 Best Podcasts of 2026",
        "url": "https://podcastreview.org/list/best-podcasts-of-2026/",
        "language": "en",
        "kind": "ranked",
        "completeness": "complete",
        "note": "",
        "sections": [
            (
                "overall",
                "",
                True,
                [
                    ("Dan Taberski's Manifesto", "Dan Taberski's Manifesto"),
                    ("Love Trapped", "Love Trapped"),
                    ("Where The River Took Us", "Where The River Took Us"),
                    ("Creation Myth", "Creation Myth"),
                    ("The Rest is Entertainment", "The Rest Is Entertainment"),
                    ("Reaching Out", "Reaching Out"),
                    ("What to Carry, What to Burn", "What to Carry, What to Burn"),
                    ("Conspirituality", "Conspirituality"),
                    ("Paper Trail", "Paper Trail"),
                    ("The Plot Thickens: Season 7", "The Plot Thickens"),
                ],
            )
        ],
    },
    {
        "id": "conversation-2026",
        "outlet": "The Conversation (via UOW)",
        "year": 2026,
        "title": "The 10 best podcasts of 2026",
        "url": "https://www.uow.edu.au/media/2026/fangirls-cold-war-and-australias-audio-archives.php",
        "language": "en",
        "kind": "ranked",
        "completeness": "complete",
        "note": "",
        "sections": [
            (
                "overall",
                "",
                True,
                [
                    ("Death of an Artist: Petra Mathers and Her Michael", "Death of an Artist"),
                    ("Discount Dave (and the Fix)", "Discount Dave"),
                    ("The Bomb: Kennedy and Khrushchev", "The Bomb"),
                    ("The Memory Tapes", "The Memory Tapes"),
                    ("Reaching Out", "Reaching Out"),
                    ("Blood Memory", "Blood Memory"),
                    ("World of Secrets: Catching My Teacher", "World of Secrets"),
                    ("Falling Tree", "Falling Tree"),
                    ("Dan Taberski's Manifesto", "Dan Taberski's Manifesto"),
                    ("Virginia", "Virginia"),
                ],
            )
        ],
    },
    {
        "id": "guardian-2026",
        "outlet": "The Guardian",
        "year": 2026,
        "title": "The 20 best podcasts of 2026",
        "url": "https://www.theguardian.com/tv-and-radio/ng-interactive/2026/dec/23/20-best-podcasts-of-2026",
        "language": "en",
        "kind": "ranked",
        "completeness": "complete",
        "note": "",
        "sections": [
            (
                "overall",
                "",
                True,
                [
                    ("I'm Not a Monster Presents: Where Is Austin Tice?", "I'm Not a Monster Presents: Where Is Austin Tice?"),
                    ("Black Box: The Chatbots", "Black Box"),
                    ("In the Dark: The Journey", "In the Dark"),
                    ("The Idiot", "The Idiot"),
                    ("Foundling", "Foundling"),
                    ("The Last 12 Weeks", "The Last 12 Weeks"),
                    ("Jacob Reed and Me", "Jacob Reed and Me"),
                    ("The Book Club", "The Book Club"),
                    ("Hit That Perfect Beat – The London Records Story", "Hit That Perfect Beat"),
                    ("Buried", "Buried"),
                    ("A History of the United States in 100 Objects", "A History of the United States in 100 Objects"),
                    ("Get Birding", "Get Birding"),
                    ("Swingers", "Swingers"),
                    ("Intimacy", "Arc"),
                    ("The Mindhunter", "The Mindhunter"),
                    ("Radical Thinking with Aditya Chakrabortty", "Radical Thinking with Aditya Chakrabortty"),
                    ("Creation Myth", "Creation Myth"),
                    ("Love + Radio: Blood Memory", "Blood Memory"),
                    ("Death of an Artist", "Death of an Artist"),
                    ("Heart", "Heart"),
                ],
            )
        ],
    },
    {
        "id": "apple-cn-2026",
        "outlet": "Apple Podcasts 中国区",
        "year": 2026,
        "title": "2026 年度精选",
        "url": "https://podcasts.apple.com/cn/room/6818659019",
        "language": "zh",
        "kind": "unranked",
        "completeness": "complete",
        "note": "",
        "sections": [
            (
                "overall",
                "",
                False,
                [
                    ("声动早咖啡", "声动早咖啡"),
                    ("知行小酒馆", "知行小酒馆"),
                    ("西西弗高速", "西西弗高速"),
                    ("怪东西Weird History", "怪东西Weird History"),
                    ("故事FM", "故事FM"),
                    ("听起来不错！", "听起来不错！"),
                    ("现场！现场！", "现场！现场！"),
                    ("果壳时间", "果壳时间"),
                    ("曳尾于涂 | 罪案纪实", "曳尾于涂 | 罪案纪实"),
                    ("小小新问 LittleNews", "小小新问 LittleNews"),
                ],
            )
        ],
    },
    {
        "id": "apple-us-2026",
        "outlet": "Apple Podcasts 美国",
        "year": 2026,
        "title": "Top Shows of 2026",
        "url": "https://variety.com/2026/digital/news/apple-podcasts-most-popular-chart-2026-1236960868/",
        "language": "en",
        "kind": "ranked",
        "completeness": "complete",
        "note": "",
        "sections": [
            (
                "overall",
                "",
                True,
                [
                    ("Crime Junkie", "Crime Junkie"),
                    ("The Daily", "The Daily"),
                    ("The Joe Rogan Experience", "The Joe Rogan Experience"),
                    ("The Mel Robbins Podcast", "The Mel Robbins Podcast"),
                    ("Good Hang with Amy Poehler", "Good Hang with Amy Poehler"),
                    ("Dateline NBC", "Dateline NBC"),
                    ("SmartLess", "SmartLess"),
                    ("This American Life", "This American Life"),
                    ("Call Her Daddy", "Call Her Daddy"),
                    ("The Shawn Ryan Show", "The Shawn Ryan Show"),
                ],
            )
        ],
    },
    {
        "id": "newyorker-2026",
        "outlet": "The New Yorker",
        "year": 2026,
        "title": "The Best Podcasts of 2026",
        "url": "https://www.newyorker.com/culture/2026-in-review/the-best-podcasts-of-2026",
        "language": "en",
        "kind": "unranked",
        "completeness": "complete",
        "note": "",
        "sections": [
            (
                "overall",
                "",
                False,
                [
                    ("Paper Trail", "Paper Trail"),
                    ("Love + Radio: Blood Memory", "Blood Memory"),
                    ("OnlyFantasy", "OnlyFantasy"),
                    ("Bear Brook: A Private Matter", "Bear Brook: A Private Matter"),
                    ("Our Town", "Our Town"),
                    ("The Idiot", "The Idiot"),
                    ("Dan Taberski's Manifesto", "Dan Taberski's Manifesto"),
                    ("Invisible Hands: The American Century", "The History Podcast"),
                    ("A History of the United States in 100 Objects", "A History of the United States in 100 Objects"),
                    ("Raven", "Raven"),
                ],
            )
        ],
    },
    {
        "id": "atlantic-2026",
        "outlet": "The Atlantic",
        "year": 2026,
        "title": "The 18 Best Podcasts of 2026",
        "url": "https://www.theatlantic.com/culture/2026/12/the-best-podcasts-of-2026-onlyfantasy-paper-trail/689461/",
        "language": "en",
        "kind": "unranked",
        "completeness": "complete",
        "note": "",
        "sections": [
            (
                "overall",
                "",
                False,
                [
                    ("Reaching Out", "Reaching Out"),
                    ("Love + Radio: Blood Memory", "Blood Memory"),
                    ("Judge Travis", "Judge Travis"),
                    ("Drug Story", "Drug Story"),
                    ("The Idiot", "The Idiot"),
                    ("Light Box", "Light Box"),
                    ("The History Bureau: Putin and the Apartment Bombs", "The History Bureau"),
                    ("In Her Defence: Breach of Trust", "In Her Defence"),
                    ("Funny You Ask with Ike Barinholtz", "Funny You Ask with Ike Barinholtz"),
                    ("Examined: The Backfire Effect", "Examined"),
                    ("Intimacy", "Arc"),
                    ("Paper Trail", "Paper Trail"),
                    ("Intention to Treat: The Race Equation", "Intention to Treat"),
                    ("OnlyFantasy", "OnlyFantasy"),
                    ("Focus: Adults in the Room", "Focus: Adults in the Room"),
                    ("Bear Hunt", "Bear Hunt"),
                    ("I'm Not a Monster Presents: Where Is Austin Tice?", "I'm Not a Monster Presents: Where Is Austin Tice?"),
                    ("What to Carry, What to Burn", "What to Carry, What to Burn"),
                ],
            )
        ],
    },
    {
        "id": "apple-cn-popular-2026",
        "outlet": "Apple Podcasts 中国区",
        "year": 2026,
        "title": "2026 年度热门节目",
        "url": "https://podcasts.apple.com/cn/grouping/193394",
        "language": "zh",
        "kind": "ranked",
        "completeness": "complete",
        "note": "",
        "sections": [
            (
                "overall",
                "",
                True,
                [
                    ("岩中花述", "岩中花述"),
                    ("自我进化论", "自我进化论"),
                    ("天真不天真", "天真不天真"),
                    ("声动早咖啡", "声动早咖啡"),
                    ("凹凸电波", "凹凸电波"),
                    ("谭立人", "谭立人"),
                    ("知行小酒馆", "知行小酒馆"),
                    ("搞钱女孩", "搞钱女孩"),
                    ("思文，败类", "思文，败类"),
                    ("All Ears English Podcast", "All Ears English Podcast"),
                ],
            )
        ],
    },
    {
        "id": "apple-cn-new-2026",
        "outlet": "Apple Podcasts 中国区",
        "year": 2026,
        "title": "2026 年度热门新节目",
        "url": "https://podcasts.apple.com/cn/grouping/193394",
        "language": "zh",
        "kind": "ranked",
        "completeness": "complete",
        "note": "",
        "sections": [
            (
                "overall",
                "",
                True,
                [
                    ("小天章", "小天章"),
                    ("她山石", "她山石"),
                    ("龟山乡", "龟山乡"),
                    ("陈鲁豫演播｜俗女养成记：写给所有女孩的情书｜女性成长故事｜影视原著", "陈鲁豫演播｜俗女养成记"),
                    ("陈果的播客｜好的，生活", "陈果的播客｜好的，生活"),
                    ("这个月的播客", "这个月的播客"),
                    ("东野圭吾短篇小说集", "东野圭吾短篇小说集"),
                    ("刘擎·夜思", "刘擎·夜思"),
                    ("怪东西Weird History", "怪东西Weird History"),
                    ("世界这七天", "世界这七天"),
                ],
            )
        ],
    },
    {
        "id": "apple-cn-subscribe-2026",
        "outlet": "Apple Podcasts 中国区",
        "year": 2026,
        "title": "2026 年度热门订阅节目",
        "url": "https://podcasts.apple.com/cn/grouping/193394",
        "language": "zh",
        "kind": "ranked",
        "completeness": "complete",
        "note": "",
        "sections": [
            (
                "overall",
                "",
                True,
                [
                    ("明朝那些事儿", "明朝那些事儿"),
                    ("被讨厌的勇气", "被讨厌的勇气"),
                    ("Knock Knock 世界", "Knock Knock 世界"),
                    ("蒙曼讲红楼梦｜百家讲坛名师开讲经典名著", "蒙曼讲红楼梦"),
                    ("一听就上瘾的中国通史", "一听就上瘾的中国通史"),
                    ("非暴力沟通", "非暴力沟通"),
                    ("三体", "三体"),
                    ("黑猫侦探社俱乐部", "黑猫侦探社俱乐部"),
                    ("停止内耗：过一个不累的人生｜不苛求自己，也别要求别人，活出自己的欢喜人生，重新掌控", "停止内耗"),
                    ("财富的底层逻辑", "财富的底层逻辑"),
                ],
            )
        ],
    },
    {
        "id": "apple-cn-art-2026",
        "outlet": "Apple Podcasts 中国区",
        "year": 2026,
        "title": "2026 年度热门艺术类节目",
        "url": "https://podcasts.apple.com/cn/grouping/193394",
        "language": "zh",
        "kind": "ranked",
        "completeness": "complete",
        "note": "",
        "sections": [
            (
                "overall",
                "",
                True,
                [
                    ("岩中花述", "岩中花述"),
                    ("文化有限", "文化有限"),
                    ("蜜獾吃书", "蜜獾吃书"),
                    ("日谈公园", "日谈公园"),
                    ("姐姐好读sisreads", "姐姐好读sisreads"),
                    ("大内密谈", "大内密谈"),
                    ("银杏树下", "银杏树下"),
                    ("半拿铁·故事篇", "半拿铁·故事篇"),
                    ("诺贝尔文学奖作品50本经典", "诺贝尔文学奖作品50本经典"),
                    ("阿弥晚安", "阿弥晚安"),
                ],
            )
        ],
    },
    {
        "id": "apple-cn-business-2026",
        "outlet": "Apple Podcasts 中国区",
        "year": 2026,
        "title": "2026 年度热门商务类节目",
        "url": "https://podcasts.apple.com/cn/grouping/193394",
        "language": "zh",
        "kind": "ranked",
        "completeness": "complete",
        "note": "",
        "sections": [
            (
                "overall",
                "",
                True,
                [
                    ("声动早咖啡", "声动早咖啡"),
                    ("知行小酒馆", "知行小酒馆"),
                    ("无人知晓", "无人知晓"),
                    ("商业就是这样", "商业就是这样"),
                    ("半拿铁 | 商业沉浮录", "半拿铁 | 商业沉浮录"),
                    ("起朱楼宴宾客", "起朱楼宴宾客"),
                    ("疯投圈", "疯投圈"),
                    ("投资ABC", "投资ABC"),
                    ("Think Fast Talk Smart: Communication Techniques", "Think Fast Talk Smart"),
                    ("中金研究院", "中金研究院"),
                ],
            )
        ],
    },
    {
        "id": "apple-cn-comedy-2026",
        "outlet": "Apple Podcasts 中国区",
        "year": 2026,
        "title": "2026 年度热门喜剧类节目",
        "url": "https://podcasts.apple.com/cn/grouping/193394",
        "language": "zh",
        "kind": "ranked",
        "completeness": "complete",
        "note": "",
        "sections": [
            (
                "overall",
                "",
                True,
                [
                    ("凹凸电波", "凹凸电波"),
                    ("肥话连篇", "肥话连篇"),
                    ("不开玩笑 Jokes Aside", "不开玩笑 Jokes Aside"),
                    ("三个火呛手", "三个火呛手"),
                    ("正经叭叭", "正经叭叭"),
                    ("谐星聊天会", "谐星聊天会"),
                    ("出逃在即", "出逃在即"),
                    ("三言两语 | 脱口秀演员闲谈录", "三言两语"),
                    ("浪里个浪", "浪里个浪"),
                    ("怡楽播客", "怡楽播客"),
                ],
            )
        ],
    },
    {
        "id": "apple-cn-culture-2026",
        "outlet": "Apple Podcasts 中国区",
        "year": 2026,
        "title": "2026 年度热门社会与文化类节目",
        "url": "https://podcasts.apple.com/cn/grouping/193394",
        "language": "zh",
        "kind": "ranked",
        "completeness": "complete",
        "note": "",
        "sections": [
            (
                "overall",
                "",
                True,
                [
                    ("搞钱女孩", "搞钱女孩"),
                    ("西西弗高速", "西西弗高速"),
                    ("不把天聊si", "不把天聊si"),
                    ("姜思达", "姜思达"),
                    ("声东击西", "声东击西"),
                    ("Round Table China", "Round Table China"),
                    ("忽左忽右", "忽左忽右"),
                    ("没理想编辑部", "没理想编辑部"),
                    ("给女孩的商业第一课", "给女孩的商业第一课"),
                    ("轻刀快马", "轻刀快马"),
                ],
            )
        ],
    },
    {
        "id": "apple-us-new-2026",
        "outlet": "Apple Podcasts 美国",
        "year": 2026,
        "title": "2026 Top New Shows",
        "url": "https://www.apple.com/newsroom/2026/11/apple-podcasts-reveals-the-top-shows-of-2026-and-introduces-replay/",
        "language": "en",
        "kind": "ranked",
        "completeness": "complete",
        "note": "",
        "sections": [
            (
                "overall",
                "",
                True,
                [
                    ("Love Trapped", "Love Trapped"),
                    ("Trace of Suspicion", "Trace of Suspicion"),
                    ("Five Miles From Home", "Five Miles From Home"),
                    ("Something About Cari", "Something About Cari"),
                    ("The Idiot", "The Idiot"),
                    ("World War II with Tom Hanks", "World War II with Tom Hanks"),
                    ("Rachel Maddow Presents: Burn Order", "Rachel Maddow Presents: Burn Order"),
                    ("Blood and Water", "Blood and Water"),
                    ("Bridge of Lies", "Bridge of Lies"),
                    ("What Happened to the McStays?", "What Happened to the McStays?"),
                ],
            )
        ],
    },
    {
        "id": "apple-us-video-2026",
        "outlet": "Apple Podcasts 美国",
        "year": 2026,
        "title": "2026 Top Video Shows",
        "url": "https://www.apple.com/newsroom/2026/11/apple-podcasts-reveals-the-top-shows-of-2026-and-introduces-replay/",
        "language": "en",
        "kind": "ranked",
        "completeness": "complete",
        "note": "",
        "sections": [
            (
                "overall",
                "",
                True,
                [
                    ("Giggly Squad", "Giggly Squad"),
                    ("IMO with Michelle Obama and Craig Robinson", "IMO with Michelle Obama and Craig Robinson"),
                    ("Khloé in Wonder Land", "Khloé in Wonder Land"),
                    ("Let's Be Honest with Kristin Cavallari", "Let's Be Honest with Kristin Cavallari"),
                    ("Las Culturistas with Matt Rogers and Bowen Yang", "Las Culturistas"),
                    ("Baby, this is Keke Palmer", "Baby, this is Keke Palmer"),
                    ("Pablo Torre Finds Out", "Pablo Torre Finds Out"),
                    ("Friends Keep Secrets", "Friends Keep Secrets"),
                    ("How to Be a Better Human", "How to Be a Better Human"),
                    ("The MeatEater Podcast", "The MeatEater Podcast"),
                ],
            )
        ],
    },
    {
        "id": "apple-us-series-2026",
        "outlet": "Apple Podcasts 美国",
        "year": 2026,
        "title": "2026 Top Series",
        "url": "https://www.apple.com/newsroom/2026/11/apple-podcasts-reveals-the-top-shows-of-2026-and-introduces-replay/",
        "language": "en",
        "kind": "ranked",
        "completeness": "complete",
        "note": "",
        "sections": [
            (
                "overall",
                "",
                True,
                [
                    ("Love Trapped", "Love Trapped"),
                    ("Betrayal", "Betrayal"),
                    ("In The Dark", "In the Dark"),
                    ("Serial", "Serial"),
                    ("Dateline Originals", "Dateline Originals"),
                    ("The Binge Cases", "The Binge Cases"),
                    ("The Telepathy Tapes", "The Telepathy Tapes"),
                    ("Trace of Suspicion", "Trace of Suspicion"),
                    ("Dr. Death", "Dr. Death"),
                    ("CounterClock", "CounterClock"),
                ],
            )
        ],
    },
    {
        "id": "apple-us-followed-2026",
        "outlet": "Apple Podcasts 美国",
        "year": 2026,
        "title": "2026 Most Followed Shows",
        "url": "https://www.apple.com/newsroom/2026/11/apple-podcasts-reveals-the-top-shows-of-2026-and-introduces-replay/",
        "language": "en",
        "kind": "ranked",
        "completeness": "complete",
        "note": "",
        "sections": [
            (
                "overall",
                "",
                True,
                [
                    ("Good Hang with Amy Poehler", "Good Hang with Amy Poehler"),
                    ("The Mel Robbins Podcast", "The Mel Robbins Podcast"),
                    ("Crime Junkie", "Crime Junkie"),
                    ("The Joe Rogan Experience", "The Joe Rogan Experience"),
                    ("Love Trapped", "Love Trapped"),
                    ("The Diary Of A CEO with Steven Bartlett", "The Diary Of A CEO with Steven Bartlett"),
                    ("The Shawn Ryan Show", "The Shawn Ryan Show"),
                    ("The Daily", "The Daily"),
                    ("The Rest Is History", "The Rest Is History"),
                    ("Live Free with Josh Howerton", "Live Free with Josh Howerton"),
                ],
            )
        ],
    },
    {
        "id": "spotify-global-2026",
        "outlet": "Spotify",
        "year": 2026,
        "title": "2026 年度全球播客榜",
        "url": "https://www.hollywoodreporter.com/business/business-news/joe-rogan-tops-spotify-podcast-list-1236766799/",
        "language": "en",
        "kind": "ranked",
        "completeness": "complete",
        "note": "",
        "sections": [
            (
                "overall",
                "",
                True,
                [
                    ("The Joe Rogan Experience", "The Joe Rogan Experience"),
                    ("The Diary Of A CEO with Steven Bartlett", "The Diary Of A CEO with Steven Bartlett"),
                    ("The Mel Robbins Podcast", "The Mel Robbins Podcast"),
                    ("This Past Weekend w/ Theo Von", "This Past Weekend w/ Theo Von"),
                    ("Huberman Lab", "Huberman Lab"),
                    ("On Purpose with Jay Shetty", "On Purpose with Jay Shetty"),
                    ("Call Her Daddy", "Call Her Daddy"),
                    ("Good Hang with Amy Poehler", "Good Hang with Amy Poehler"),
                    ("Crime Junkie", "Crime Junkie"),
                    ("The Shawn Ryan Show", "The Shawn Ryan Show"),
                ],
            )
        ],
    },
    {
        "id": "spotify-us-2026",
        "outlet": "Spotify",
        "year": 2026,
        "title": "2026 年度美国播客榜",
        "url": "https://www.hollywoodreporter.com/business/business-news/joe-rogan-tops-spotify-podcast-list-1236766799/",
        "language": "en",
        "kind": "ranked",
        "completeness": "complete",
        "note": "",
        "sections": [
            (
                "overall",
                "",
                True,
                [
                    ("The Joe Rogan Experience", "The Joe Rogan Experience"),
                    ("This Past Weekend w/ Theo Von", "This Past Weekend w/ Theo Von"),
                    ("Crime Junkie", "Crime Junkie"),
                    ("The Shawn Ryan Show", "The Shawn Ryan Show"),
                    ("Good Hang with Amy Poehler", "Good Hang with Amy Poehler"),
                    ("The Diary Of A CEO with Steven Bartlett", "The Diary Of A CEO with Steven Bartlett"),
                    ("The Mel Robbins Podcast", "The Mel Robbins Podcast"),
                    ("Call Her Daddy", "Call Her Daddy"),
                    ("Huberman Lab", "Huberman Lab"),
                    ("The Tucker Carlson Show", "The Tucker Carlson Show"),
                ],
            )
        ],
    },
    {
        "id": "harmonyos-2026",
        "outlet": "HarmonyOS",
        "year": 2026,
        "title": "2026 年度先锋榜 · 年度人气音频播客",
        "url": "https://biz.ifeng.com/c/8z6ydQvljoT",
        "language": "zh",
        "kind": "unranked",
        "completeness": "complete",
        "note": "",
        "sections": [
            (
                "overall",
                "",
                False,
                [
                    ("岩中花述", "岩中花述"),
                    ("声动早咖啡", "声动早咖啡"),
                    ("自我进化论", "自我进化论"),
                    ("知行小酒馆", "知行小酒馆"),
                    ("搞钱女孩", "搞钱女孩"),
                    ("黑猫侦探社", "黑猫侦探社"),
                    ("凹凸电波", "凹凸电波"),
                    ("半拿铁 | 商业沉浮录", "半拿铁 | 商业沉浮录"),
                    ("日谈公园", "日谈公园"),
                    ("不把天聊si", "不把天聊si"),
                ],
            )
        ],
    },
    {
        "id": "nio-radio-2026",
        "outlet": "NIO Radio",
        "year": 2026,
        "title": "2026 年度十大播客",
        "url": "https://m.weibo.cn/detail/5372734554768697",
        "language": "zh",
        "kind": "unranked",
        "completeness": "complete",
        "note": "",
        "sections": [
            (
                "overall",
                "",
                False,
                [
                    ("半拿铁 | 商业沉浮录", "半拿铁 | 商业沉浮录"),
                    ("疯投圈", "疯投圈"),
                    ("津津有味", "津津有味"),
                    ("电波未来", "电波未来"),
                    ("故事FM", "故事FM"),
                    ("商业就是这样", "商业就是这样"),
                    ("忽左忽右", "忽左忽右"),
                    ("声动早咖啡", "声动早咖啡"),
                    ("歪波音室", "Vibration 歪波音室"),
                    ("知行小酒馆", "知行小酒馆"),
                ],
            )
        ],
    },
]

# Explicit Apple lookup ids for shows whose catalog title differs from the list title,
# and for 2026 shows that iTunes Search does not surface reliably.
SHOW_SPECS: dict[str, dict] = {
    "Creation Myth": {"lookup": 1896881241, "alt_lookup": [1651894021]},
    "The Plot Thickens": {"lookup": 1504732282},
    "The Rest Is Entertainment": {"lookup": 1718287198},
    "What to Carry, What to Burn": {"lookup": 1896260781},
    "Conspirituality": {"lookup": 1515827446},
    "Paper Trail": {"lookup": 1896058335},
    "Dan Taberski's Manifesto": {"lookup": 6784815230},
    "Love Trapped": {"lookup": 1878220033},
    "Where The River Took Us": {"lookup": 1896345297},
    "Discount Dave": {"lookup": 6834570610},
    "The Memory Tapes": {"lookup": 6795817700},
    "Reaching Out": {"lookup": 6802824181},
    "The Last 12 Weeks": {"lookup": 1896908186},
    "The Idiot": {"lookup": 1884735227},
    "Foundling": {"lookup": 6787941804},
    "Falling Tree": {"lookup": 6812121787},
    "Virginia": {"lookup": 1616444281},
    "Black Box": {"lookup": 1731314182, "aliases": ["Black Box: The Chatbots"]},
    "The Book Club": {"lookup": 1876049295},
    "Hit That Perfect Beat": {"lookup": 1895816843, "aliases": ["Hit That Perfect Beat – The London Records Story"]},
    "World of Secrets": {"lookup": 1704480561},
    "Swingers": {"lookup": 1896918232},
    "Buried": {"lookup": 1665683379},
    "Get Birding": {"lookup": 1551111133},
    "The Bomb": {"lookup": 1524778767, "aliases": ["The Bomb: Kennedy and Khrushchev"]},
    "In the Dark": {"lookup": 1148175292, "aliases": ["In the Dark: The Journey"]},
    "I'm Not a Monster Presents: Where Is Austin Tice?": {"lookup": 1540251892},
    "Arc": {"lookup": 1680746134, "aliases": ["Intimacy"]},
    "A History of the United States in 100 Objects": {"lookup": 394775318},
    "Radical Thinking with Aditya Chakrabortty": {
        "lookup": 136697472,
        "feed": "https://www.theguardian.com/politics/series/politicsweekly/podcast.xml",
        "feed_note": "manual:guardian-politics-weekly-feed",
    },
    "Blood Memory": {
        "lookup": 84389707,
        "aliases": ["Love + Radio: Blood Memory", "Love and Radio: Blood Memory"],
        "artwork_from_feed": True,
    },
    "Heart": {"lookup": 6805984512},
    "In Her Defence": {
        "lookup": 1707875517,
        "aliases": ["In Her Defence: Breach of Trust"],
    },
    "Las Culturistas": {
        "lookup": 1092361338,
        "aliases": ["Las Culturistas with Matt Rogers and Bowen Yang"],
    },
    "On Purpose with Jay Shetty": {"lookup": 1450994021},
    "The Binge Cases": {"lookup": 1525807626},
    "Think Fast Talk Smart": {
        "lookup": 1494989268,
        "aliases": ["Think Fast Talk Smart: Communication Techniques"],
    },
    "The History Podcast": {
        "lookup": 1745306259,
        "aliases": ["Invisible Hands: The American Century"],
    },
    "CounterClock": {
        "lookup": 1489482036,
        "feed": "https://feeds.simplecast.com/MTPwrbcY",
        "feed_note": "manual:simplecast-feed",
        "artwork_from_feed": True,
    },
    # Audible-exclusive show without a public RSS feed: keep it clickable in the
    # archive (cover + ranking history), with metadata from the publisher page.
    "The Mindhunter": {
        "name": "The Mindhunter",
        "direct": {
            "feedUrl": "",
            "artwork": "https://m.media-amazon.com/images/I/51DgGUeRQ1L._SL500_.jpg",
            "author": "BBC Studios · Francisco Garcia",
            "genre": "True Crime",
            "resolution": "unresolved",
            "resolutionNote": "audible-original:no-public-rss",
        },
    },
}


def norm(s: str) -> str:
    s = unicodedata.normalize("NFKC", s).lower().replace("&", "and")
    return re.sub(r"[^0-9a-z\u4e00-\u9fff]+", "", s)


def query_variants(name: str) -> list[str]:
    out = [name]
    for sep in [" | ", "｜", "：", ":", " - ", " – ", "…", "..." ]:
        if sep in name:
            head = name.split(sep, 1)[0].strip()
            if len(norm(head)) >= 2:
                out.append(head)
                break
    return list(dict.fromkeys([v.strip() for v in out if v.strip()]))


def request_json(url: str) -> dict:
    last: Exception | None = None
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
    best: tuple[int, int, dict] | None = None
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
        "appleNameRaw": hit.get("collectionName") or hit.get("trackName") or "",
        "appleUrl": hit.get("trackViewUrl") or "",
        "resolution": "apple",
        "resolutionNote": note,
    }


def latest_episode_artwork(feed_url: str) -> str:
    try:
        req = urllib.request.Request(feed_url, headers={"User-Agent": "MyTranscript/0.1"})
        with urllib.request.urlopen(req, timeout=25) as resp:
            raw = resp.read(4_000_000)
        root = ET.fromstring(raw)
        itunes = "{http://www.itunes.com/dtds/podcast-1.0.dtd}"
        items = root.findall("./channel/item")
        for item in items[:12]:
            title = (item.findtext("title") or "")
            if "blood memory" in title.lower():
                img = item.find(f"{itunes}image")
                if img is not None and img.get("href"):
                    return img.get("href", "")
        img = root.find(f"./channel/{itunes}image")
        if img is not None and img.get("href"):
            return img.get("href", "")
    except Exception:  # noqa: BLE001
        pass
    return ""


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
    if "direct" in spec:
        rec = dict(spec["direct"])
        rec.setdefault("appleId", None)
        rec.setdefault("appleUrl", None)
        rec.setdefault("appleName", None)
        rec.setdefault("episodeCount", 0)
        return rec
    lookup_id = spec.get("lookup")
    if lookup_id:
        cache_key = f"lookup:{lookup_id}"
        if cache_key not in cache:
            hit = None
            for cand in [lookup_id] + list(spec.get("alt_lookup", [])):
                try:
                    h = fetch_lookup(cand)
                except Exception:  # noqa: BLE001
                    h = None
                if h and h.get("feedUrl"):
                    hit = h
                    break
            cache[cache_key] = record_from_apple(hit, f"lookup:{lookup_id}")
            cache[cache_key]["appleNameRaw"] = hit.get("collectionName") if hit else ""
        rec = dict(cache[cache_key])
    else:
        names = [key] + list(spec.get("aliases", [])) + entry_names
        lang = "zh" if any("\u4e00" <= ch <= "\u9fff" for ch in key) else "en"
        countries = ["cn", "us"] if lang == "zh" else ["us", "gb", "au", "ca"]
        cache_key = f"search26|{key}"
        rec = cache.get(cache_key)
        if not rec or rec.get("resolutionNote") == "error":
            hit = None
            note = "unresolved"
            for term in query_variants(key)[:2]:
                for country in countries:
                    try:
                        results = fetch_search(term, country)
                    except Exception:  # noqa: BLE001
                        continue
                    hit = pick_hit(results, [key] + list(spec.get("aliases", [])))
                    if hit:
                        note = f"{country}:{term}:matched"
                        break
                if hit:
                    break
            rec = record_from_apple(hit, note)
            cache[cache_key] = rec
    rec = dict(rec)
    if spec.get("feed"):
        rec["feedUrl"] = spec["feed"]
        rec["resolution"] = "manual"
        rec["resolutionNote"] = spec.get("feed_note", "manual")
    if spec.get("artwork_from_feed") and rec.get("feedUrl"):
        art_key = f"feedart:{rec['feedUrl']}"
        if art_key not in cache:
            cache[art_key] = latest_episode_artwork(rec["feedUrl"])
        if cache[art_key]:
            rec["artwork"] = cache[art_key]
    rec.setdefault("appleId", None)
    rec.setdefault("appleUrl", None)
    rec.setdefault("appleName", None)
    rec.setdefault("episodeCount", 0)
    rec.setdefault("artwork", "")
    rec.setdefault("author", "")
    rec.setdefault("genre", "")
    rec.setdefault("feedUrl", "")
    rec.setdefault("resolution", "unresolved")
    rec.setdefault("resolutionNote", "unresolved")
    return rec


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()

    data = json.loads(OUT.read_text(encoding="utf-8"))
    cache = json.loads(CACHE.read_text(encoding="utf-8")) if CACHE.exists() else {}

    # Idempotent: drop the previous 2026 edition and any shows left orphaned by it.
    old_lists = [l for l in data["lists"] if l.get("year") != 2026]
    referenced = {
        e["showId"]
        for l in old_lists
        for sec in l.get("sections", [])
        for e in sec.get("entries", [])
    }
    base_shows = [s for s in data["shows"] if s["id"] in referenced]
    taken = {s["id"] for s in base_shows}
    by_norm: dict[str, dict] = {}
    for s in base_shows:
        by_norm[norm(s["name"])] = s
        for a in s.get("aliases", []):
            by_norm.setdefault(norm(a), s)

    # Gather canonical show keys -> display names used by 2026 entries.
    entry_names: dict[str, list[str]] = {}
    for l in LISTS:
        for _, _, _, entries in l["sections"]:
            for (listed, key) in entries:
                entry_names.setdefault(key, [])
                if listed not in entry_names[key]:
                    entry_names[key].append(listed)

    new_shows: list[dict] = []
    show_ids: dict[str, str] = {}
    pending: list[tuple[str, list[str]]] = []
    for key, names in entry_names.items():
        existing = by_norm.get(norm(key))
        if existing:
            show_ids[key] = existing["id"]
        else:
            pending.append((key, names))

    print(f"resolving {len(pending)} new shows (lazy cache: {len(cache)})...")
    with concurrent.futures.ThreadPoolExecutor(max_workers=4) as ex:
        futs = {ex.submit(resolve_show, key, names, cache): key for key, names in pending}
        for fut in concurrent.futures.as_completed(futs):
            key = futs[fut]
            rec = fut.result()
            spec = SHOW_SPECS.get(key, {})
            display_name = spec.get("name", key)
            sid = slug_id(display_name, taken)
            show_ids[key] = sid
            aliases = list(spec.get("aliases", []))
            for n in entry_names[key]:
                if n != display_name and n not in aliases:
                    aliases.append(n)
            ok = rec.get("feedUrl", "").startswith(("http://", "https://"))
            manual = rec.get("resolution") == "manual"
            new_shows.append(
                {
                    "id": sid,
                    "name": display_name,
                    "language": "zh" if any("\u4e00" <= ch <= "\u9fff" for ch in display_name) else "en",
                    "aliases": aliases,
                    "feedUrl": rec.get("feedUrl") or None,
                    "artwork": rec.get("artwork") or None,
                    "author": rec.get("author") or None,
                    "genre": rec.get("genre") or None,
                    "episodeCount": rec.get("episodeCount") or 0,
                    "appleId": rec.get("appleId"),
                    "appleName": rec.get("appleName") or None,
                    "appleUrl": rec.get("appleUrl") or None,
                    "resolution": "manual" if manual else ("apple" if ok else "unresolved"),
                    "resolutionNote": rec.get("resolutionNote") or "",
                }
            )
            print(
                f"  {key}: {rec.get('resolution')} | {rec.get('appleName') or '-'} | "
                f"{'feed' if ok else 'NO FEED'} | art={'yes' if rec.get('artwork') else 'no'}"
            )

    new_lists: list[dict] = []
    for l in LISTS:
        sections = []
        total = 0
        for (name, title, ranked, entries) in l["sections"]:
            out_entries = []
            for i, (listed, key) in enumerate(entries, start=1):
                out_entries.append(
                    {
                        "rank": i if ranked else None,
                        "name": listed,
                        "showId": show_ids[key],
                    }
                )
            total += len(out_entries)
            sections.append(
                {"name": name, "title": title, "ranked": ranked, "entries": out_entries}
            )
        new_lists.append(
            {
                "id": l["id"],
                "outlet": l["outlet"],
                "year": l["year"],
                "title": l["title"],
                "url": l["url"],
                "language": l["language"],
                "kind": l["kind"],
                "completeness": l["completeness"],
                "coverage": {"collected": total, "total": total},
                "note": l["note"],
                "sections": sections,
            }
        )

    data["generatedAt"] = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    data["lists"] = new_lists + old_lists
    data["shows"] = base_shows + sorted(new_shows, key=lambda s: s["name"].lower())

    unresolved = [s["name"] for s in data["shows"] if not (s.get("feedUrl") or "").startswith(("http://", "https://"))]
    print(
        f"lists={len(data['lists'])} entries={sum(l['coverage']['collected'] for l in data['lists'])} "
        f"shows={len(data['shows'])} unresolved={len(unresolved)}"
    )
    if unresolved:
        print("  unresolved:", ", ".join(unresolved[:30]), "..." if len(unresolved) > 30 else "")

    if args.dry_run:
        return 0
    CACHE.write_text(json.dumps(cache, ensure_ascii=False, indent=2), encoding="utf-8")
    OUT.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"wrote {OUT}")
    return 0


if __name__ == "__main__":
    sys.exit(main())