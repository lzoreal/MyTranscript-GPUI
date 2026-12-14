#!/usr/bin/env python3
"""读取 cargo check 的 unused_imports 诊断，按 span 精确删名字/整行。"""
import json
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
env = {"CARGO_TARGET_DIR": "D:\\gpui-target"}
proc = subprocess.run(
    ["cargo", "check", "--lib", "--message-format", "json", "--quiet"],
    cwd=ROOT, capture_output=True, text=True, env={**__import__("os").environ, **env},
)

targets = {}
for line in proc.stdout.splitlines():
    try:
        m = json.loads(line)
    except Exception:
        continue
    if m.get("reason") != "compiler-message":
        continue
    msg = m["message"]
    if (msg.get("code") or {}).get("code") != "unused_imports":
        continue
    sp = msg["spans"][0]
    targets.setdefault(sp["file_name"], []).append((sp["byte_start"], sp["byte_end"], msg["message"], sp))

for rel, items in targets.items():
    p = ROOT / rel
    data = p.read_bytes()
    text = data.decode("utf-8")
    # 字符索引不可直接对应字节，这里用 bytes 操作，行边界也在 bytes 上找
    for bs, be, message, sp in sorted(items, reverse=True):
        line_start = data.rfind(b"\n", 0, bs) + 1
        line_end = data.find(b"\n", be)
        if line_end == -1:
            line_end = len(data)
        line = data[line_start:line_end].decode("utf-8", "ignore")
        strip = line.strip()
        if strip.startswith("use ") and strip.endswith(";"):
            rest = strip[len("use "):-1]
            if rest.count("::") <= 2 and "{" not in rest and "," not in rest:
                data = data[:line_start] + data[line_end + 1:]
                continue
        left = data[line_start:bs]
        right = data[be:line_end]
        if right.lstrip().startswith(b","):
            be += right.index(b",") + 1
            while be < len(data) and data[be:be + 1] in (b" ", b"\n"):
                be += 1
        elif left.rstrip().endswith(b","):
            bs -= len(left) - len(left.rstrip()) + 1
        data = data[:bs] + data[be:]
    p.write_bytes(data)
    print("fixed", rel)
