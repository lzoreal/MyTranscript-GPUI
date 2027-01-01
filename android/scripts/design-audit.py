#!/usr/bin/env python3
"""MyTranscript Android 设计系统门禁（纯标准库，只读扫描 ui/*.kt）。

在 ui-audit.py（字号 / 颜色 / 圆角 / 触控 / 动效 / 玻璃边界）之上补齐 2026-12-25 的收敛项：

1. 间距节奏：padding(...) / spacedBy(...) 里禁止直接写 12 / 20 / 28.dp，必须走 Space.S / M / L
   （其余 2–10dp 微调值允许字面量；只收口三档主间距，不把微调抬成主间距）。
2. 空态：每个 EmptyHint(...) 调用必须带 icon = ...，不允许只剩一句话的空态。
3. 底栏避让：dockBottomInset 只允许出现在底栏可见屏与叠在底栏上的浮层；且这些屏必须至少用一处
   （防回退：RadioScreen 实测底部瓦片被底栏压住 ~36dp）。
4. 圆形按钮：CircleButton 的 size 只能取已登记的四档（36 二级页顶栏 / 38 一级页·浮层·行内 /
   46 电台播放页副操作 / 50 Dock 主圆钮）；新增尺寸先收敛再登记，不允许 40 这类中间档回潮。
5. 加载骨架：SkeletonBlock 不得是零调用死代码；ReaderScreen 文字稿加载态必须走 SkeletonBlock。
6. 原语唯一：共享原语（EmptyHint / SkeletonBlock / PrimaryPill / CircleButton / MeSection /
   SettingGroupCard / SectionLabel / MeLibraryRow / QueueGroupLabel / CrumbBar）不得有第二份定义。

用法：python android/scripts/design-audit.py [--json out/design-audit.json]
退出码 0 = 全部门禁通过；1 = 有违规项。
"""
from __future__ import annotations

import argparse
import collections
import json
import re
import sys
from pathlib import Path

# 与 Ui.kt 的 Space 对象一一对应（只换名不改值）。
SPACE_TOKENS = {"12": "Space.S", "20": "Space.M", "28": "Space.L"}

# 底栏可见屏（ChromeVisibility.shouldShowAppDock 白名单）+ 叠在底栏之上的播客库 / 搜索浮层。
DOCK_ALLOWED = {
    "WallScreen", "RadioScreen", "DiscoverScreen", "EpisodeScreen", "ShowScreen",
    "LibraryScreen", "SearchOverlay",
}
# Ui.kt 定义 dockBottomInset 本身。
DOCK_EXEMPT = {"Ui"}

CIRCLE_SIZES = {"36", "38", "46", "50"}

UNIQUE_PRIMITIVES = [
    "EmptyHint", "SkeletonBlock", "PrimaryPill", "CircleButton", "MeSection",
    "SettingGroupCard", "SectionLabel", "MeLibraryRow", "QueueGroupLabel", "CrumbBar",
]


def read(p: Path) -> str:
    return p.read_text(encoding="utf-8")


def mask(code: str) -> str:
    """把注释与字符串字面量替换为空格（保持长度），避免扫描/配对命中注释里的示例代码。"""
    out = list(code)
    i, n = 0, len(code)
    while i < n:
        c = code[i]
        if c == "/" and i + 1 < n and code[i + 1] == "/":
            j = code.find("\n", i)
            j = n if j < 0 else j
            for k in range(i, j):
                out[k] = " "
            i = j
        elif c == "/" and i + 1 < n and code[i + 1] == "*":
            j = code.find("*/", i + 2)
            j = n if j < 0 else j + 2
            for k in range(i, j):
                if code[k] != "\n":
                    out[k] = " "
            i = j
        elif c == '"':
            j = i + 1
            while j < n:
                if code[j] == "\\":
                    j += 2
                    continue
                if code[j] == '"':
                    j += 1
                    break
                if code[j] == "\n":
                    break
                j += 1
            for k in range(i, j):
                out[k] = " "
            i = j
        else:
            i += 1
    return "".join(out)


def balanced_calls(src: str, name: str) -> list[tuple[int, str]]:
    """返回 name(...) 调用的 (起始行号, 完整调用文本)；跳过 fun name( 定义。"""
    calls = []
    for m in re.finditer(rf"(?<![\w.]){re.escape(name)}\s*\(", src):
        prefix = src[max(0, m.start() - 4):m.start()]
        if prefix.endswith("fun "):
            continue
        depth, j = 1, m.end()
        while j < len(src) and depth > 0:
            if src[j] == "(":
                depth += 1
            elif src[j] == ")":
                depth -= 1
            j += 1
        line = src.count("\n", 0, m.start()) + 1
        calls.append((line, src[m.start():j]))
    return calls


def check_space_rhythm(ui_files: list[Path]) -> tuple[list[str], dict]:
    errors: list[str] = []
    metrics = {"spaceS": 0, "spaceM": 0, "spaceL": 0, "literalRhythm": 0}
    for f in ui_files:
        code = read(f)
        masked = mask(code)
        for k, tok in SPACE_TOKENS.items():
            metrics["space" + tok.split(".")[1]] += len(re.findall(rf"\b{re.escape(tok)}\b", masked))
        for pat in (r"\.padding\s*\(", r"\bspacedBy\s*\("):
            for mm in re.finditer(pat, masked):
                depth, j = 1, mm.end()
                while j < len(masked) and depth > 0:
                    if masked[j] == "(":
                        depth += 1
                    elif masked[j] == ")":
                        depth -= 1
                    j += 1
                region = masked[mm.end():j - 1]
                for vm in re.finditer(r"(?<![\w.])(\d+(?:\.\d+)?)\.dp\b", region):
                    val = vm.group(1)
                    if val in SPACE_TOKENS:
                        metrics["literalRhythm"] += 1
                        line = masked.count("\n", 0, mm.end() + vm.start()) + 1
                        errors.append(
                            f"{f.name}:{line}: 主间距 {val}dp 直接写字面量，应改用 {SPACE_TOKENS[val]}"
                        )
    if metrics["spaceS"] + metrics["spaceM"] + metrics["spaceL"] == 0:
        errors.append("ui/*.kt 未使用任何 Space token（Space.S/M/L）")
    return errors, metrics


def check_empty_hints(ui_files: list[Path]) -> tuple[list[str], dict]:
    errors: list[str] = []
    metrics = {"total": 0, "withIcon": 0, "withAction": 0}
    for f in ui_files:
        src = mask(read(f))
        for line, call in balanced_calls(src, "EmptyHint"):
            metrics["total"] += 1
            if re.search(r"\bicon\s*=", call):
                metrics["withIcon"] += 1
            else:
                errors.append(f"{f.name}:{line}: EmptyHint 缺少 icon（空态不能只有一句话）")
            if re.search(r"\bactionText\s*=", call) and re.search(r"\bonAction\s*=", call):
                metrics["withAction"] += 1
    return errors, metrics


def check_dock_inset(ui_files: list[Path]) -> tuple[list[str], dict]:
    errors: list[str] = []
    users: dict[str, int] = collections.Counter()
    for f in ui_files:
        if f.stem in DOCK_EXEMPT:
            continue
        n = len(re.findall(r"\bdockBottomInset\s*\(", mask(read(f))))
        if not n:
            continue
        users[f.stem] = n
        if f.stem not in DOCK_ALLOWED:
            errors.append(f"{f.name}: 无底栏屏误用 dockBottomInset（会多留 74–146dp 空白）")
    for name in sorted(DOCK_ALLOWED):
        if users.get(name, 0) == 0:
            errors.append(f"{name}.kt: 底栏可见却没有调用 dockBottomInset（底部内容会被底栏压住）")
    return errors, {"users": dict(sorted(users.items()))}


def check_circle_sizes(ui_files: list[Path]) -> tuple[list[str], dict]:
    errors: list[str] = []
    sizes: dict[str, int] = collections.Counter()
    total = 0
    for f in ui_files:
        src = mask(read(f))
        for line, call in balanced_calls(src, "CircleButton"):
            total += 1
            m = re.search(r"\bsize\s*=\s*([^,)]+)", call)
            if m is None:
                sizes["38"] += 1  # 默认 38.dp
                continue
            expr = m.group(1).strip()
            dm = re.fullmatch(r"(\d+(?:\.\d+)?)\.dp", expr)
            if dm is None:
                errors.append(f"{f.name}:{line}: CircleButton size 不是字面量档位（{expr}）")
                continue
            sizes[dm.group(1)] += 1
            if dm.group(1) not in CIRCLE_SIZES:
                errors.append(
                    f"{f.name}:{line}: CircleButton size={dm.group(1)}dp 不在已登记档位 {sorted(CIRCLE_SIZES)}"
                )
    return errors, {"total": total, "sizes": dict(sorted(sizes.items(), key=lambda kv: float(kv[0])))}


def check_skeletons(ui_files: list[Path]) -> tuple[list[str], dict]:
    errors: list[str] = []
    per_file: dict[str, int] = {}
    for f in ui_files:
        n = len(balanced_calls(mask(read(f)), "SkeletonBlock")) if f.stem != "CommonUi" else 0
        if n:
            per_file[f.stem] = n
    total = sum(per_file.values())
    if total == 0:
        errors.append("SkeletonBlock 零调用（死代码）：请接入真实加载态或移除")
    reader = next((f for f in ui_files if f.stem == "ReaderScreen"), None)
    if reader is not None and "SkeletonBlock" not in read(reader):
        errors.append("ReaderScreen.kt: 文字稿加载态未使用 SkeletonBlock")
    return errors, {"calls": total, "byFile": per_file}


def check_unique_primitives(ui_files: list[Path]) -> list[str]:
    errors: list[str] = []
    for comp in UNIQUE_PRIMITIVES:
        defs = []
        for f in ui_files:
            if re.search(rf"\bfun\s+{re.escape(comp)}\s*\(", mask(read(f))):
                defs.append(f.name)
        if len(defs) > 1:
            errors.append(f"{comp} 有 {len(defs)} 份定义（{', '.join(defs)}），应收敛为 1 份")
    return errors


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--json", help="把审计结果另存为 JSON")
    args = ap.parse_args()

    script = Path(__file__).resolve()
    repo = script.parents[2] if script.parent.name == "scripts" else Path.cwd()
    ui_dir = repo / "android" / "app" / "src" / "main" / "java" / "com" / "myt" / "cover" / "ui"
    ui_files = sorted(ui_dir.glob("*.kt"))
    if not ui_files:
        print(f"design-audit: 找不到 UI 源码目录 {ui_dir}", file=sys.stderr)
        return 2

    space_errs, space_metrics = check_space_rhythm(ui_files)
    empty_errs, empty_metrics = check_empty_hints(ui_files)
    dock_errs, dock_metrics = check_dock_inset(ui_files)
    circle_errs, circle_metrics = check_circle_sizes(ui_files)
    skel_errs, skel_metrics = check_skeletons(ui_files)
    dup_errs = check_unique_primitives(ui_files)

    errors = space_errs + empty_errs + dock_errs + circle_errs + skel_errs + dup_errs
    report = {
        "ok": not errors,
        "metrics": {
            "spaceTokenUsage": space_metrics,
            "emptyHint": empty_metrics,
            "dockInset": dock_metrics,
            "circleButton": circle_metrics,
            "skeleton": skel_metrics,
            "uniquePrimitives": len(UNIQUE_PRIMITIVES),
        },
        "errors": errors,
    }

    print("Design audit")
    print(
        f"  Space token: S={space_metrics['spaceS']} M={space_metrics['spaceM']} "
        f"L={space_metrics['spaceL']}（字面量残留 {space_metrics['literalRhythm']}）"
    )
    print(
        f"  EmptyHint: {empty_metrics['total']} 处，{empty_metrics['withIcon']} 处带图标，"
        f"{empty_metrics['withAction']} 处带出路按钮"
    )
    print(f"  dockBottomInset: {dock_metrics['users']}")
    print(f"  CircleButton: {circle_metrics['total']} 处，尺寸 {circle_metrics['sizes']}")
    print(f"  SkeletonBlock: {skel_metrics['calls']} 处 {skel_metrics['byFile']}")
    if errors:
        print(f"FAIL ({len(errors)})")
        for e in errors:
            print(f"  - {e}")
    else:
        print("PASS")

    if args.json:
        out = Path(args.json)
        out.parent.mkdir(parents=True, exist_ok=True)
        out.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")

    return 0 if not errors else 1


if __name__ == "__main__":
    raise SystemExit(main())