#!/usr/bin/env python3
"""把 `impl AppState` 型大文件按方法名切成 `src/<mod>/*.rs`（一次性迁移工具）。

python tools/split_impl_mod.py player|settings
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]

PLANS = {
    "player": {
        "src": ROOT / "src/player.rs",
        "dir": ROOT / "src/player",
        "preamble": (1, 12),
        "modules": {
            "overlay": ["player_overlay"],
            "live": ["live_overlay"],
            "drawer_tools": ["tools_drawer", "tools_action"],
            "chapters": ["chapters_popover"],
            "drawer_episodes": ["episodes_drawer"],
            "typesheet": ["typesheet"],
            "sheet": ["sheet_overlay", "sheet_title", "sheet_body", "sheet_frame"],
            "sheet_arms_a": [
                "sheet_arm_add_playlist", "sheet_arm_chapters", "sheet_arm_queue",
                "sheet_arm_speed", "sheet_arm_downloads", "sheet_arm_add_rss",
                "sheet_arm_radio_q", "sheet_arm_add_station", "sheet_arm_note_show",
            ],
            "sheet_arms_b": ["sheet_arm_builtin", "sheet_arm_intensive", "sheet_arm_tools",
                             "sheet_arm_type"],
            "reader_page": ["page_reader", "reader_bar"],
            "reader_full": ["reader_full"],
            "episode": ["page_episode"],
            "episode_console": ["page_episode_console"],
        },
    },
    "settings": {
        "src": ROOT / "src/settings.rs",
        "dir": ROOT / "src/settings",
        "preamble": (1, 10),
        "modules": {
            "ops": ["opml_import", "opml_export", "opml_write", "check_subscriptions"],
            "layout": [
                "gate", "module_on", "pane_of", "pick_now", "apply_pick", "slide_now",
                "apply_slide", "slider_row", "apply_togg", "pick_row", "toggle_row",
            ],
            "page": ["page_settings"],
            "pane_play": ["pane_play", "pane_modules", "pane_nav", "pane_sidebar"],
            "pane_model": ["pane_study", "pane_models", "pane_plugins"],
            "pane_reader": ["pane_reader"],
            "pane_theme": ["pane_theme"],
            "pane_misc": ["pane_auto", "pane_rss", "pane_data", "pane_about"],
        },
    },
}


def read_lines(p):
    return Path(p).read_text(encoding="utf-8").split("\n")


def impl_bounds(lines):
    start = next(i for i, l in enumerate(lines) if l == "impl AppState {")
    end = None
    for i in range(start + 1, len(lines)):
        if re.match(r"^(pub(?:\(crate\))? )?fn \w+", lines[i]):
            # 往回找最近的顶层 }
            for j in range(i - 1, start, -1):
                if lines[j] == "}":
                    end = j
                    break
            break
    if end is None:
        end = max(i for i, l in enumerate(lines) if l == "}")
    return start, end


def methods(lines, s, e):
    rx = re.compile(r"^    (?:pub(?:\(crate\))? )?fn (\w+)")
    return [(m.group(1), i) for i in range(s + 1, e) if (m := rx.match(lines[i]))]


def spanned(lines, fn_i, s):
    """函数起点（含紧贴其上的文档注释）。"""
    i = fn_i
    while i - 1 > s:
        t = lines[i - 1].lstrip()
        if t.startswith("///") or t.startswith("#["):
            i -= 1
        else:
            break
    return i


def trim(chunk):
    while chunk and chunk[-1].strip() == "":
        chunk.pop()
    while chunk:
        t = chunk[-1].lstrip()
        if t.startswith("///") or t.startswith("#[") or t.startswith("//"):
            chunk.pop()
        else:
            break
    return chunk


def main(which):
    plan = PLANS[which]
    lines = read_lines(plan["src"])
    s, e = impl_bounds(lines)
    table = methods(lines, s, e)
    names = {n: i for n, i in table}
    owner = {k: m for m, ks in plan["modules"].items() for k in ks}
    missing = [k for k in owner if k not in names]
    if missing:
        raise SystemExit(f"缺少方法: {missing}")

    chunks = {m: [] for m in plan["modules"]}
    keep = []
    for idx, (name, i) in enumerate(table):
        end = table[idx + 1][1] if idx + 1 < len(table) else e
        c = trim(lines[spanned(lines, i, s):end])
        (chunks[owner[name]] if name in owner else keep).append(c)

    preamble = lines[plan["preamble"][0] - 1:plan["preamble"][1]]
    pre = lines[plan["preamble"][1]:s]
    d = plan["dir"]
    d.mkdir(exist_ok=True)
    mods = []
    for m, cs in chunks.items():
        if not cs:
            continue
        mods.append(m)
        txt = "\n".join(preamble + ["", f"use crate::{which}::*;", "", "impl AppState {"] +
                        sum(cs, []) + ["}", ""])
        txt = re.sub(r"^    fn ", "    pub(crate) fn ", txt, flags=re.M)
        txt = re.sub(r"\n{3,}", "\n\n", txt)
        (d / f"{m}.rs").write_text(txt, encoding="utf-8")

    leftover = sum(keep, [])
    tail = lines[e + 1:]
    body = preamble + pre + [f"mod {m};" for m in mods] + [""]
    if leftover:
        body += ["impl AppState {"] + leftover + ["}", ""]
    body += tail
    txt = "\n".join(body)
    txt = re.sub(r"^fn ", "pub(crate) fn ", txt, flags=re.M)
    txt = re.sub(r"\n{3,}", "\n\n", txt)
    (d / "mod.rs").write_text(txt, encoding="utf-8")
    plan["src"].unlink()
    print(f"{which}: {len(mods)} 个模块")


if __name__ == "__main__":
    main(sys.argv[1])
