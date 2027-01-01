#!/usr/bin/env python3
"""P2 去重合并规则单测（仅标准库 unittest）。"""
from __future__ import annotations

import pathlib
import sys
import unittest

SCRIPT_DIR = pathlib.Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

from radio_dedupe import dedupe_rows, names_compatible, station_score, url_soft_key  # noqa: E402


class RadioDedupeTest(unittest.TestCase):
    def test_soft_url_ignores_scheme_www_port_and_fragment(self) -> None:
        self.assertEqual(
            url_soft_key("http://www.a.example:80/x/#frag"),
            url_soft_key("https://a.example/x"),
        )
        self.assertNotEqual(url_soft_key("https://a.example/x"), url_soft_key("https://a.example/y"))

    def test_names_compatible(self) -> None:
        self.assertTrue(names_compatible("Heart UK", "heart uk"))
        self.assertTrue(names_compatible("J1 HITS", "J1 Hits (HTTP)"))
        self.assertTrue(names_compatible("BFBS Edge", "BFBS Edge"))
        self.assertFalse(names_compatible("J1 HITS", "J1 Gold (HTTP)"))
        self.assertFalse(names_compatible("Z100", "Z100 WHTZ FM 100.3 New York"))

    def test_dedupe_prefers_cooltv_and_merges_metadata_plus_legacy_ids(self) -> None:
        rows = [
            {
                "stationuuid": "iprd:a", "name": "181.FM Power 181", "url_resolved": "https://www.listen.example/live",
                "country": "United States", "country_code": "US", "homepage": "https://181.fm",
                "language": "english", "favicon": "https://181.fm/icon.png", "bitrate": 128,
                "categories": ["music"], "subcategories": ["pop"], "tags": "音乐",
            },
            {
                "stationuuid": "cooltv:a", "name": "Power 181 (Top 40)", "url_resolved": "http://listen.example/live/",
                "country": "美国", "country_code": "US", "epg_config": "{\"a\":1}",
                "categories": ["music"], "subcategories": ["pop"], "tags": "音乐",
            },
        ]
        out, mappings = dedupe_rows(rows)
        self.assertEqual(len(out), 1)
        survivor = out[0]
        self.assertEqual(survivor["stationuuid"], "cooltv:a")
        self.assertEqual(survivor["legacy_ids"], ["iprd:a"])
        self.assertEqual(survivor["homepage"], "https://181.fm")
        self.assertEqual(survivor["language"], "english")
        self.assertEqual(survivor["bitrate"], 128)
        self.assertEqual(mappings, {"iprd:a": "cooltv:a"})

    def test_alt_url_merges_only_compatible_names(self) -> None:
        rows = [
            {
                "stationuuid": "cooltv:hit", "name": "J1 HITS", "url_resolved": "https://a.example/hit.mp3",
                "country": "Japan", "country_code": "JP", "alt_urls": ["https://b.example/hit-http.mp3"],
            },
            {
                "stationuuid": "rb:hit", "name": "J1 Hits (HTTP)", "url_resolved": "https://b.example/hit-http.mp3",
                "country": "Japan", "country_code": "JP",
            },
            {
                "stationuuid": "cooltv:gold", "name": "J1 GOLD", "url_resolved": "https://a.example/gold.mp3",
                "country": "Japan", "country_code": "JP", "alt_urls": ["https://b.example/hit-http.mp3"],
            },
        ]
        out, mappings = dedupe_rows(rows)
        ids = [r["stationuuid"] for r in out]
        self.assertIn("cooltv:hit", ids)
        self.assertNotIn("rb:hit", ids)
        self.assertIn("cooltv:gold", ids)
        self.assertEqual(mappings, {"rb:hit": "cooltv:hit"})

    def test_source_priority(self) -> None:
        cool = {"stationuuid": "cooltv:x", "name": "X", "url_resolved": "http://x.example/a"}
        rb = {"stationuuid": "uuid", "name": "X", "url_resolved": "https://x.example/a", "favicon": "f", "bitrate": 128}
        self.assertEqual(station_score(cool)[0], 0)
        self.assertLess(station_score(cool)[0], station_score(rb)[0])


if __name__ == "__main__":
    unittest.main()
