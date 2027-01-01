#!/usr/bin/env python3
"""P1 数据清洗规则单测（仅标准库 unittest，CI 可直接跑）。"""
from __future__ import annotations

import json
import pathlib
import subprocess
import sys
import tempfile
import unittest

SCRIPT_DIR = pathlib.Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

from radio_quality import (  # noqa: E402
    clean_url,
    country_code_for,
    decode_html_entities,
    homepage_suspect_reason,
    normalize_bitrate,
    normalize_codec,
    normalize_language,
)


class RadioQualityTest(unittest.TestCase):
    def test_entities_only_decode_semicolon_forms(self) -> None:
        self.assertEqual(
            decode_html_entities("https://a.example/?x=1&amp;y=2&#38;z=3"),
            "https://a.example/?x=1&y=2&z=3",
        )
        # 查询参数 &par= 不能被误当成 HTML 实体。
        self.assertEqual(
            decode_html_entities("https://a.example/?a=1&par=2"),
            "https://a.example/?a=1&par=2",
        )

    def test_clean_url_strips_fragment_but_keeps_scheme(self) -> None:
        self.assertEqual(clean_url(" http://a.example/s#W "), "http://a.example/s")
        self.assertEqual(clean_url("https://a.example/s?a=1&amp;b=2#x"), "https://a.example/s?a=1&b=2")

    def test_homepage_suspect_rules(self) -> None:
        self.assertEqual(homepage_suspect_reason("https://encrypted-tbn0.gstatic.com/images?q=1", ""), "host")
        self.assertEqual(homepage_suspect_reason("https://a.example/logo.png", ""), "ext")
        self.assertEqual(
            homepage_suspect_reason("https://a.example/x.ico", "https://a.example/x.ico"), "equals_favicon")
        self.assertEqual(homepage_suspect_reason("https://a.example/", "https://a.example/logo.png"), "")

    def test_country_code_mapping_is_conservative(self) -> None:
        self.assertEqual(country_code_for("中国"), "CN")
        self.assertEqual(country_code_for("United States"), "US")
        self.assertEqual(country_code_for("Côte d'Ivoire"), "CI")
        self.assertEqual(country_code_for("金斯顿"), "")
        self.assertEqual(country_code_for(""), "")

    def test_language_and_media_validation(self) -> None:
        self.assertEqual(normalize_language(" English , Spanish"), "english,spanish")
        self.assertEqual(normalize_language(None), "")
        self.assertEqual(normalize_codec("unknown", "https://a.example/live.m3u8"), ("HLS", "inferred"))
        self.assertEqual(normalize_codec("UNKNOWN", "https://a.example/live"), ("", "cleared_unknown"))
        self.assertEqual(normalize_codec("mp3", ""), ("MP3", ""))
        self.assertEqual(normalize_bitrate(128), (128, False))
        self.assertEqual(normalize_bitrate(0), (0, False))
        self.assertEqual(normalize_bitrate(64000), (0, True))
        self.assertEqual(normalize_bitrate(-1), (0, True))
        self.assertEqual(normalize_bitrate("192"), (192, False))

    def test_enrichment_cleans_new_links_before_publish(self) -> None:
        from radio_enrich import normalize_catalog_fields

        rows = [
            {
                "stationuuid": "enriched", "name": "E", "url_resolved": "https://e.example/live",
                "favicon": "https://e.example/logo.png?id=43&amp;cache=1#frag",
                "homepage": "https://e.example/logo.png#homepage",
                "alt_urls": ["https://e.example/live", "https://e.example/backup?a=1&amp;b=2#x",
                             "https://e.example/backup?a=1&b=2"],
                "country": "中国", "codec": "mp3", "bitrate": 128,
            },
        ]
        normalize_catalog_fields(rows)
        row = rows[0]
        self.assertEqual(row["favicon"], "https://e.example/logo.png?id=43&cache=1")
        self.assertEqual(row["homepage"], "")
        self.assertEqual(row["homepage_raw"], "https://e.example/logo.png#homepage")
        self.assertEqual(row["alt_urls"], ["https://e.example/backup?a=1&b=2"])
        self.assertEqual(row["country_code"], "CN")
        before = json.dumps(row, ensure_ascii=False, sort_keys=True)
        normalize_catalog_fields(rows)
        self.assertEqual(json.dumps(row, ensure_ascii=False, sort_keys=True), before)

    def test_cleanup_is_idempotent_on_fixture(self) -> None:
        rows = [
            {
                "stationuuid": "a", "name": "A", "url_resolved": "https://a.example/live#frag",
                "favicon": "https://a.example/logo.png?x=1&amp;y=2", "homepage": "https://a.example/logo.png",
                "country": "United States", "codec": "", "bitrate": 9999, "builtin": False,
                "categories": ["music"], "subcategories": ["variety"], "tags": "音乐",
                "source_tags": "music", "language": " English ",
            },
            {
                "stationuuid": "b", "name": "B", "url_resolved": "https://b.example/live.m3u8",
                "favicon": "", "homepage": "https://b.example/", "country": "中国",
                "codec": "UNKNOWN", "bitrate": 0, "builtin": False,
                "categories": ["music"], "subcategories": ["variety"], "tags": "音乐",
                "source_tags": "music",
            },
        ]
        with tempfile.TemporaryDirectory() as td:
            fd = pathlib.Path(td)
            seed = fd / "seed.json"
            taxonomy = fd / "taxonomy.json"
            report = fd / "report.json"
            seed.write_text(json.dumps(rows, ensure_ascii=False), encoding="utf-8")
            taxonomy.write_text(json.dumps({"version": 1, "seed_sha256": "", "seed_count": 0, "seed_bytes": 0}), encoding="utf-8")
            cmd = [sys.executable, str(SCRIPT_DIR / "radio_cleanup.py"), "--seed", str(seed),
                   "--taxonomy", str(taxonomy), "--report", str(report)]
            first = subprocess.run(cmd, capture_output=True, text=True, check=False)
            self.assertEqual(first.returncode, 0, first.stderr)
            after1 = seed.read_bytes()
            first_doc = json.loads(after1.decode("utf-8"))
            a, b = first_doc
            self.assertEqual(a["url_resolved"], "https://a.example/live")
            self.assertEqual(a["favicon"], "https://a.example/logo.png?x=1&y=2")
            self.assertEqual(a["homepage"], "")
            self.assertEqual(a["homepage_raw"], "https://a.example/logo.png")
            self.assertEqual(a["country_code"], "US")
            self.assertEqual(a["language"], "english")
            self.assertEqual(a["bitrate"], 0)
            self.assertEqual(b["codec"], "HLS")
            self.assertEqual(b["country_code"], "CN")
            tax = json.loads(taxonomy.read_text(encoding="utf-8"))
            self.assertEqual(tax["seed_count"], 2)
            self.assertEqual(tax["seed_bytes"], len(after1))
            second = subprocess.run(cmd, capture_output=True, text=True, check=False)
            self.assertEqual(second.returncode, 0, second.stderr)
            self.assertEqual(after1, seed.read_bytes())


if __name__ == "__main__":
    unittest.main()
