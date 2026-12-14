#!/usr/bin/env python3
"""按函数名把超长 impl 文件切成子模块（一次性迁移工具，不是运行时依赖）。

用法：python tools/split_mod.py app
计划写在 PLANS 里：源文件 -> [(目标模块, [函数名...])]，mod.rs 保留未列出的成员。
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]

PLANS = {
    "app": {
        "src": ROOT / "src/app.rs",
        "dir": ROOT / "src/app",
        "preamble": (3, 20),
        "struct_head": (1, 88),
        "impl": (89, 3938),
        "verbatim": {"render": (3970, 4173)},
        "tail": [(3940, 3968), (4175, 0)],
        "modules": {
            "boot": ["apply_env_defaults"],
            "theme": ["cycle_theme", "glass_backdrop", "crt_layer", "palette"],
            "chrome_nav": ["nav_row", "sidebar"],
            "chrome_bar": ["console_strip", "topbar"],
            "chrome_mini": ["mini_player", "toast_layer"],
            "ai": [
                "after_field_edit", "probe_ai", "tr_config", "tr_ready",
                "probe_translate", "ensure_graph", "apply_loudness",
                "transcribe_current", "apply_asr", "tr_prime",
            ],
            "feed_ops": [
                "sync_custom_episodes", "subscribe_feed", "pump_feed_queue",
                "online_search", "subscribe_hit",
            ],
            "video": [
                "start_clock", "video_current", "video_saved_pos", "video_import",
                "video_open", "video_toggle", "video_seek", "start_video_asr",
                "video_clock", "video_total", "video_cue",
            ],
            "tick": ["tick"],
            "persist": ["restore", "save"],
            "share": ["share_action", "repeat_cue", "share_cue_card"],
            "playback": [
                "load_doc_for", "cues", "play_current", "toggle_play", "set_playing",
                "set_elapsed", "skip_by", "tune_any", "tune_station", "sleep_cycle",
                "set_sleep", "set_volume", "current_episode", "next_episode",
                "prev_episode", "play_index", "play_episode", "enqueue",
            ],
            "float": ["mini_snap", "float_sync", "toggle_float"],
            "playlists": ["import_paths", "pl_new", "pl_add", "pl_confirm", "pl_play", "pl_del"],
            "marks": [
                "toggle_fav", "bookmark_secs", "bookmark_id", "bookmark_on",
                "toggle_bookmark_cue", "jump_to_bookmark", "chapters", "ratio",
            ],
        },
    },
}


def read_lines(path):
    return Path(path).read_text(encoding="utf-8").splitlines(keepends=True)


def method_table(lines, start, end):
    rx = re.compile(r"^    (?:pub(?:\(crate\))? )?fn (\w+)")
    out = []
    for i in range(start - 1, end):
        m = rx.match(lines[i])
        if m:
            out.append((m.group(1), i + 1))
    return out


def span_start(lines, fn_line, floor):
    i = fn_line - 1
    while i - 1 >= floor:
        s = lines[i - 1].lstrip()
        if s.startswith("///") or s.startswith("#[") or s.startswith("//!"):
            i -= 1
        else:
            break
    return i + 1


def cut(lines, start, end, floor=0):
    if end == 0:
        end = len(lines)
    body = lines[start - 1:end]
    while body and body[-1].strip() == "":
        body.pop()
    # 下一个函数的文档注释/属性会落进上一个切片，这里剥掉
    while body:
        s = body[-1].lstrip()
        if s.startswith("///") or s.startswith("#[") or s.startswith("//"):
            body.pop()
        else:
            break
    return body


def dedent_impl(chunks):
    """impl 内成员原缩进 4 空格；脱离 impl 的成员去掉一级缩进。"""
    out = []
    for chunk in chunks:
        for line in chunk:
            out.append(line[4:] if line.startswith("    ") else line)
    return out


def merge_mods(plan):
    owned = {}
    for mod, keys in plan["modules"].items():
        for k in keys:
            owned[k] = mod
    return owned


def main(which):
    plan = PLANS[which]
    lines = read_lines(plan["src"])
    impl_s, impl_e = plan["impl"]
    table = method_table(lines, impl_s, impl_e)
    owned = merge_mods(plan)

    for mod, names in plan["modules"].items():
        for n in names:
            if n not in [t[0] for t in table]:
                raise SystemExit(f"未找到函数 {n}（{which}）")

    bodies = {mod: [] for mod in plan["modules"]}
    leftovers = []
    for idx, (name, line) in enumerate(table):
        end = table[idx + 1][1] - 1 if idx + 1 < len(table) else impl_e
        if idx + 1 == len(table) and lines[end - 1].strip() == "}":
            end -= 1
        chunk = cut(lines, span_start(lines, line, impl_s), end)
        if name in owned:
            bodies[owned[name]].append(chunk)
        else:
            leftovers.append(chunk)

    preamble = cut(lines, plan["preamble"][0], plan["preamble"][1]) + ["\nuse crate::app::*;\n"]

    dir_path = plan["dir"]
    dir_path.mkdir(parents=True, exist_ok=True)
    mod_names = []

    for mod, chunks in bodies.items():
        if not chunks:
            continue
        mod_names.append(mod)
        text = "".join(list(preamble) + ["\nimpl AppState {\n"] + sum(chunks, []) + ["}\n"])
        text = re.sub(r"^    fn ", "    pub(crate) fn ", text, flags=re.M)
        text = re.sub(r"\n{3,}", "\n\n", text)
        (dir_path / f"{mod}.rs").write_text(text, encoding="utf-8")

    for mod, (a, b) in plan.get("verbatim", {}).items():
        mod_names.append(mod)
        text = "".join(list(preamble) + ["\n"] + cut(lines, a, b) + ["\n"])
        (dir_path / f"{mod}.rs").write_text(re.sub(r"\n{3,}", "\n\n", text), encoding="utf-8")

    mods_block = "\n".join(f"mod {m};" for m in mod_names) + "\n"
    head = cut(lines, plan["struct_head"][0], plan["struct_head"][1])
    body = list(head) + ["\n" + mods_block + "\n", "impl AppState {\n"] + sum(leftovers, []) + ["}\n"]
    for a, b in plan.get("tail", []):
        body += cut(lines, a, b)
        body.append("\n")
    text = re.sub(r"^fn ", "pub(crate) fn ", "".join(body), flags=re.M)
    text = re.sub(r"\n{3,}", "\n\n", text)
    (dir_path / "mod.rs").write_text(text, encoding="utf-8")
    plan["src"].unlink()
    print(f"{which}: 切出 {len(mod_names)} 个模块")


if __name__ == "__main__":
    main(sys.argv[1])
