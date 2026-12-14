import json
import os
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
env = {**os.environ, "CARGO_TARGET_DIR": "D:\\gpui-target"}
out = subprocess.run(
    ["cargo", "check", "--lib", "--message-format", "json", "--quiet"],
    cwd=ROOT, capture_output=True, text=True, env=env,
).stdout

files = set()
for line in out.splitlines():
    try:
        m = json.loads(line)
    except Exception:
        continue
    if m.get("reason") != "compiler-message":
        continue
    msg = m["message"]
    if (msg.get("code") or {}).get("code") != "unused_imports":
        continue
    if "gpui::prelude" not in msg["message"]:
        continue
    files.add(msg["spans"][0]["file_name"])

for rel in files:
    p = ROOT / rel
    ls = p.read_text(encoding="utf-8").split("\n")
    keep = [l for l in ls if l.strip() != "use gpui::prelude::*;"]
    p.write_text("\n".join(keep), encoding="utf-8")
    print("dropped prelude:", rel)
