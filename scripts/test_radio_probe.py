#!/usr/bin/env python3
"""P3 探测规则单测（仅标准库 unittest）。"""
from __future__ import annotations

import pathlib
import sys
import unittest

SCRIPT_DIR = pathlib.Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

from radio_probe import codec_match, detect_media_signature, sample_rows  # noqa: E402


class RadioProbeTest(unittest.TestCase):
    def test_detects_signatures(self) -> None:
        self.assertEqual(detect_media_signature(b"#EXTM3U\n#EXTINF:1\n")[0], "HLS")
        self.assertEqual(detect_media_signature(b"\xef\xbb\xbf#EXTM3U\n")[0], "HLS")
        self.assertEqual(detect_media_signature(b"ID3\x04\x00\x00\x00\x00\x00\x00" + b"\xff\xfb\x90\x00")[0], "MP3")
        self.assertEqual(detect_media_signature(b"\xff\xf1\x50\x80")[0], "AAC")
        self.assertEqual(detect_media_signature(b"OggS\x00\x02" + b"\x00" * 30 + b"OpusHead")[0], "OPUS")
        self.assertEqual(detect_media_signature(b"OggS\x00\x02" + b"\x00" * 30)[0], "OGG")
        self.assertEqual(detect_media_signature(b"fLaC\x00\x00")[0], "FLAC")
        self.assertEqual(detect_media_signature(b"<!doctype html><html>")[0], "HTML")
        self.assertEqual(detect_media_signature(b"")[0], "")

    def test_codec_match(self) -> None:
        self.assertTrue(codec_match("MP3", "MP3"))
        self.assertTrue(codec_match("AAC+", "AAC"))
        self.assertTrue(codec_match("AAC,H.264", "AAC"))
        self.assertTrue(codec_match("OGG", "OPUS"))
        self.assertIsNone(codec_match("", "HLS"))
        self.assertIsNone(codec_match("", ""))
        self.assertFalse(codec_match("MP3", "AAC"))
        self.assertTrue(codec_match("HLS", "", "application/vnd.apple.mpegurl"))
        self.assertIsNone(codec_match("", "", "application/vnd.apple.mpegurl"))

    def test_sampling_is_deterministic_and_stratified(self) -> None:
        rows = [{"stationuuid": f"cooltv:{i}", "url_resolved": "https://a"} for i in range(5)]
        rows += [{"stationuuid": f"iprd:{i}", "url_resolved": "https://b"} for i in range(5)]
        rows += [{"stationuuid": f"{i:08d}-x", "url_resolved": "https://c"} for i in range(5)]
        a = [r["stationuuid"] for r in sample_rows(rows, 9, 1)]
        b = [r["stationuuid"] for r in sample_rows(rows, 9, 1)]
        self.assertEqual(a, b)
        self.assertEqual(len(a), 9)
        self.assertEqual(len(set(a)), 9)
        self.assertGreaterEqual(sum(1 for x in a if x.startswith("cooltv:")), 3)
        self.assertGreaterEqual(sum(1 for x in a if x.startswith("iprd:")), 3)


if __name__ == "__main__":
    unittest.main()
