#!/usr/bin/env python3
"""把 src/pages.rs 按页面域拆成 src/pages/ 子模块。

规则：
- 按 `^    fn `（impl AppState 的顶层方法）切块，每块到下一个方法前为止；
- 块按函数名分到 home/library/discover/list/search/queue/history/inbox/mod；
- 方法可见性改成 pub(super)：拆开后 mod.rs 要能调用兄弟模块里的方法；
- 导入块原样复制到每个文件（不依赖 use super::* 的再导出细节）。
"""
import re
import sys
from pathlib import Path

SRC = Path(r"D:\gpui-probe\src\pages.rs")
OUT = Path(r"D:\gpui-probe\src\pages")

GROUPS = {
    "home": ["page_home", "home_maxi", "home_poster", "home_news", "home_plate", "home_console"],
    "library": ["library_console", "page_library", "episode_row", "open_show", "page_show",
                "open_show_latest", "open_reader_latest", "index_episodes"],
    "discover": ["discover_console", "page_discover", "radio_load", "radio_console",
                 "page_subs_console", "page_radio"],
    "list": ["downloads_console", "local_console", "page_video", "page_local_files",
             "page_downloads", "scan_audio"],
    "search": ["search_console", "page_search"],
    "queue": ["page_queue", "move_queue_item"],
    "history": ["page_history"],
    "inbox": ["inbox_console", "favorites_console", "notes_console", "modes_console",
              "page_inbox", "page_stats", "page_favorites", "page_bookmarks", "page_notes",
              "page_modes"],
}
MOD_TITLE = {
    "home": "//! 首页五种形态：原型 / 苹果 / Spotify / 报纸 / 播控台，按主题包分派。",
    "library": "//! 播客库 + 单集页：卡片网格、单集信息、单集/章节列表。",
    "discover": "//! 发现页、电台页（含自建电台 / 订阅面板）。",
    "list": "//! 本地文件、下载、视频集这几类「列表型」页面。",
    "search": "//! 搜索页：结果分组与空态。",
    "queue": "//! 播放队列：拖动排序与位置换算。",
    "history": "//! 收听历史：按天分组的流水。",
    "inbox": "//! 收件箱 / 收藏 / 书签 / 笔记 / 模式 / 统计 六个次级页面。",
}

text = SRC.read_text(encoding="utf-8")
lines = text.split("\n")

impl_start = next(i for i, l in enumerate(lines) if re.match(r"^impl AppState \{", l))
impl_end = next(i for i, l in enumerate(lines) if re.match(r"^impl DragGhost \{", l))
# impl 的右花括号：impl_end 之前最后一个顶层 '}'
close_idx = max(i for i in range(impl_start, impl_end) if lines[i].rstrip() == "}")

header = lines[:impl_start]
tail = lines[impl_end:]

method_re = re.compile(r"^    (pub )?fn ([A-Za-z0-9_]+)")
starts = [(i, bool(pub), name) for i, l in enumerate(lines)
          if (m := method_re.match(l)) and i < impl_end
          for pub, name in [(m.group(1), m.group(2))]]

chunks = []
for k, (idx, is_pub, name) in enumerate(starts):
    end = starts[k + 1][0] if k + 1 < len(starts) else close_idx
    body = lines[idx:end]
    while body and not body[-1].strip():
        body.pop()
    if not is_pub:
        body[0] = body[0].replace("    fn ", "    pub(super) fn ", 1)
    chunks.append((name, "\n".join(body)))

# 头部：拆成「文档注释 + 导入 + 自由项」
doc_end = next(i for i, l in enumerate(header) if not l.startswith("//!"))

imports, used = [], set()
i = doc_end
while i < len(header):
    if header[i].startswith("use "):
        stmt = [header[i]]
        depth = header[i].count("{") - header[i].count("}")
        while not stmt[-1].rstrip().endswith(";") or depth > 0:
            i += 1
            stmt.append(header[i])
            depth += header[i].count("{") - header[i].count("}")
        imports.append("\n".join(stmt))
        used.update(range(i - len(stmt) + 1, i + 1))
    i += 1

free_items = "\n".join(l for k, l in enumerate(header) if k >= doc_end and k not in used).strip("\n")

byname = dict(chunks)
assigned = {name: mod for mod, names in GROUPS.items() for name in names}
rest = [(n, b) for n, b in chunks if n not in assigned]

if rest:
    print("未分组，落在 mod.rs：", [n for n, _ in rest])

OUT.mkdir(parents=True, exist_ok=True)
imp = "\n".join(imports)

for mod, names in GROUPS.items():
    missing = [n for n in names if n not in byname]
    if missing:
        print(f"[warn] {mod} 缺函数：{missing}")
    body = "\n\n".join(byname[n] for n in names if n in byname)
    (OUT / f"{mod}.rs").write_text(
        f"{MOD_TITLE[mod]}\n\n{imp}\nuse super::*;\n\nimpl AppState {{\n{body}\n}}\n",
        encoding="utf-8",
    )

mod_decls = "\n".join(f"mod {m};" for m in GROUPS)
docs = "\n".join(header[:doc_end])
mod_body = "\n\n".join(b for _, b in rest)
(OUT / "mod.rs").write_text(
    f"{docs}\n\n{imp}\n\n{mod_decls}\n\n{free_items}\n\n"
    f"impl AppState {{\n{mod_body}\n}}\n\n" + "\n".join(tail) + "\n",
    encoding="utf-8",
)
print(f"完成：{len(GROUPS)} 个子模块 + mod.rs；方法 {len(chunks)} 个，未分组 {len(rest)} 个")
