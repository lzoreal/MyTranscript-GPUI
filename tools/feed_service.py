#!/usr/bin/env python3
"""把 feed.rs 的全局缓存段删掉（已搬进 services::feed::FeedService）。"""
from pathlib import Path

p = Path(__file__).resolve().parents[1] / "src/feed.rs"
ls = p.read_text(encoding="utf-8").split("\n")


def find(s, start=0):
    for i in range(start, len(ls)):
        if ls[i].startswith(s):
            return i
    raise SystemExit(f"找不到 {s}")


a = find("// —— Apple 榜单（发现页 排行榜） ——")
b = find("// —— 电台（radio-browser 公开目录） ——")
c = find("static RADIO:")
d = find("const RADIO_BASE")
e = find("pub fn ensure_radio() {")
f = find("// ---------------- 全网搜索（Apple Podcasts 目录） ----------------")
ls = ls[:a] + ls[b:c] + ls[d:e] + ls[f:]
p.write_text("\n".join(ls), encoding="utf-8")
print("feed.rs ->", len(ls), "lines")
