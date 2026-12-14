#!/usr/bin/env python3
"""按标识符出现情况裁剪模块里的 use 语句（迁移辅助，跑完可删）。

只处理单层/嵌套花括号的 `use ...;`，`*` 与 `as _` 一律保留。
"""
import re
import sys
from pathlib import Path


def split_leaves(stmt):
    body = stmt[len("use "):].rstrip(";").strip()
    out, buf, depth = [], [], 0
    for ch in body:
        if ch == "{":
            depth += 1
            buf.append(ch)
        elif ch == "}":
            depth -= 1
            buf.append(ch)
        elif ch == "," and depth == 0:
            out.append("".join(buf).strip())
            buf = []
        else:
            buf.append(ch)
    if buf:
        out.append("".join(buf).strip())
    leaves = []
    for part in out:
        if not part:
            continue
        m = re.match(r"^(.*)\{(.*)\}$", part, re.S)
        if m:
            prefix = m.group(1)
            for sub in m.group(2).split(","):
                sub = sub.strip()
                if sub:
                    leaves.append((prefix, sub))
        else:
            leaves.append(("", part))
    return leaves


def leaf_name(prefix, leaf):
    leaf = leaf.strip()
    if leaf.endswith("*") or leaf.endswith("as _"):
        return None
    if leaf == "self":
        return prefix.rstrip(":").split("::")[-1]
    name = leaf.split(" as ")[0]
    return name.split("::")[-1]


def clean(text):
    # 分离 use 区与正文
    uses = list(re.finditer(r"(?ms)^use [^;]*?;", text))
    body = re.sub(r"(?ms)^use [^;]*?;", "", text)
    # `//!` 模块文档必须在文件最前
    inner_doc = []
    for line in body.split("\n"):
        if line.startswith("//!"):
            inner_doc.append(line)
        elif line.strip() == "" and not inner_doc:
            continue
        else:
            break
    # 去注释与字符串后再统计标识符，避免注释里的词误判为“用到”
    probe = re.sub(r"(?s)/\*.*?\*/", "", body)
    probe = re.sub(r"//[^\n]*", "", probe)
    probe = re.sub(r'r?#*"[^"\n]*"', "", probe)
    words = set(re.findall(r"(?<!::)\b[A-Za-z_]\w*\b", probe))
    groups = {}
    for m in uses:
        stmt = m.group(0)
        for prefix, leaf in split_leaves(stmt):
            name = leaf_name(prefix, leaf)
            if name is None or name in words:
                groups.setdefault(prefix, []).append(leaf)
    out = []
    for prefix, leaves in groups.items():
        if prefix:
            out.append(f"use {prefix}{{{', '.join(dict.fromkeys(leaves))}}};")
        else:
            out.extend(f"use {l};" for l in dict.fromkeys(leaves))
    head = "\n".join(inner_doc)
    return head + "\n" + "\n".join(out) + "\n" + body.replace(head, "", 1).lstrip("\n")


def main(paths):
    for p in paths:
        p = Path(p)
        p.write_text(clean(p.read_text(encoding="utf-8")), encoding="utf-8")
        print("cleaned", p.name)


if __name__ == "__main__":
    main(sys.argv[1:])
