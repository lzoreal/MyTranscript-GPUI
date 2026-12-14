#!/usr/bin/env python3
"""reader_full：顶部条抽到 reader_top.rs；episode：拆两页（episode / episode_console）。"""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]

# --- reader_top ---
p = ROOT / "src/player/reader_full.rs"
ls = p.read_text(encoding="utf-8").split("\n")
a = next(i for i, l in enumerate(ls) if l.startswith("    pub(crate) fn reader_full_top"))
b = len(ls) - 1
while ls[b].strip() != "}":
    b -= 1
while ls[b - 1].strip() == "":
    b -= 1
block = ls[a:b]
header = ls[:14]  # 文档 + use 块 + use crate::player::*
new = header + ["", "impl AppState {"] + block + ["}", ""]
(ROOT / "src/player/reader_top.rs").write_text("\n".join(new), encoding="utf-8")
p.write_text("\n".join(ls[:a] + ["}", ""]), encoding="utf-8")

# --- episode ---
ep = ROOT / "src/player/episode.rs"
ls = ep.read_text(encoding="utf-8").split("\n")
split_at = next(i for i, l in enumerate(ls) if l.startswith("    /// 单集页（console）"))
head = ls[:split_at]
tail = ls[split_at:]
while tail and tail[-1].strip() == "":
    tail.pop()
assert tail[-1] == "}"
tail = tail[:-1]
console = ls[:14] + ["", "impl AppState {"] + tail + ["}", ""]
(ROOT / "src/player/episode_console.rs").write_text("\n".join(console), encoding="utf-8")
ep.write_text("\n".join(head + ["}", ""]), encoding="utf-8")

mod = ROOT / "src/player/mod.rs"
txt = mod.read_text(encoding="utf-8")
txt = txt.replace("mod episode;", "mod episode;\nmod episode_console;\nmod reader_top;")
mod.write_text(txt, encoding="utf-8")
print("ok")
