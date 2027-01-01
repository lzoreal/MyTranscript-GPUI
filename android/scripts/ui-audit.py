#!/usr/bin/env python3
"""myTranscript Android UI 静态门禁（仅标准库）。

只读扫描 `app/src/main/java/com/myt/cover/ui/*.kt` 与 `MainActivity.kt`，
度量并卡死本轮的视觉/可访问性/动效回归项：

1. 字号：fontSize 字面量/条件分支不得小于 12sp。
2. 玻璃边界：只有 `Ui.kt` 的 `mtGlassSurface` 可以直调 `liquidGlassSurface`；
   页面不得再直接挂 `glassSaturatedBlurEffect`。
3. 触控热区：`cleanClick` / `cleanCombinedClick` 必须经过 `minimumInteractiveComponentSize`；
   页面不得绕过它们直调 `clickable`；`CircleButton` 必须传 `contentDescription`。
4. 视觉 token：`ui/*.kt` 里的 `Color(0x...)`（除 `Ui.kt` token 定义）与
   `RoundedCornerShape(<数字>.dp)` 字面量必须为 0 处。
5. 动效：`tween` 必须全部走 `Motion.*` 角色（字面量 0 处），且任何时长不得超过 560ms。
6. Motion 3.0（v2）：字面量缓动/spring 仅允许 `Motion.kt`；`rememberInfiniteTransition` 仅允许
   `ui/motion/AmbientMotion.kt`；恒真 `AnimatedVisibility` 死动画 = 0；`ui/*.kt` `delay(` ≤10（输出台账）；
   `collectIsPressedAsState` = 0；`positionInRoot(` ≤3；`cleanClick` 必经 `motionPress`，`GlassSheet` 与
   `DismissFollowBox` 必经 `predictiveDismiss`。

用法：python android/scripts/ui-audit.py [--json out/ui-audit.json]
退出码 0 = 全部门禁通过；1 = 有违规项。
"""
from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

MIN_FONT_SP = 12.0
MAX_HEX_OUTSIDE_TOKENS = 0
MAX_RADIUS_LITERALS = 0
MAX_LITERAL_TWEEN_MS = 560
MAX_LITERAL_TWEENS = 0
# ---- v2（Motion 3.0）预算 ----
MOTION_TOKEN_FILE = "Motion.kt"
AMBIENT_FILE = "AmbientMotion.kt"
MAX_LITERAL_EASINGS = 0
MAX_LITERAL_SPRINGS = 0
MAX_INFINITE_TRANSITIONS = 0
MAX_DEAD_ANIMATIONS = 0
MAX_DELAY_CALLS = 10
MAX_POSITION_IN_ROOT = 3


def read(p: Path) -> str:
    return p.read_text(encoding="utf-8")


def strip_line_comment(line: str) -> str:
    # 足够应付本仓库 UI 源码：不在字符串里的 // 注释直接截断。
    for i, ch in enumerate(line):
        if ch == "/" and i + 1 < len(line) and line[i + 1] == "/":
            return line[:i]
    return line


def scan_font_sizes(ui_files: list[Path]) -> tuple[list[str], int]:
    errors: list[str] = []
    fontSize_lines = 0
    for f in ui_files:
        lines = read(f).splitlines()
        for i, raw in enumerate(lines, 1):
            line = strip_line_comment(raw)
            # 默认参数 fontSize: TextUnit = 15.sp 同样必须走 TypeScale。
            m_param = re.search(r"fontSize\s*:\s*TextUnit\s*=\s*(\d+(?:\.\d+)?)\.sp", line)
            if m_param:
                errors.append(
                    f"{f.name}:{i}: 参数默认 fontSize={m_param.group(1)}sp 未走 TypeScale"
                )
            m = re.search(r"fontSize\s*=", line)
            if not m:
                continue
            fontSize_lines += 1
            # 取 fontSize = 之后到顶层逗号（或行尾）的表达式，避免把 letterSpacing 算进来。
            expr = line[m.end():]
            depth = 0
            cut = len(expr)
            for j, ch in enumerate(expr):
                if ch in "([{":
                    depth += 1
                elif ch in ")]}":
                    if depth == 0:
                        cut = j
                        break
                    depth -= 1
                elif ch == "," and depth == 0:
                    cut = j
                    break
            expr = expr[:cut]
            for v in re.findall(r"(?<![\d.])(\d+(?:\.\d+)?)\.sp", expr):
                errors.append(
                    f"{f.name}:{i}: fontSize 使用字面量 {v}sp，必须改用 TypeScale 角色 :: {raw.strip()}"
                )
            # 多行 when 分支：`cond -> 17.sp` / `else -> 12.sp` 同样不允许字面量。
            if re.search(r"\bwhen\b", expr) and not re.search(r"\.sp", expr):
                for k in range(i, min(len(lines), i + 8)):
                    nxt = strip_line_comment(lines[k]).strip()
                    bm = re.search(r"->\s*(?:if\s*\([^)]*\)\s*)?(\d+(?:\.\d+)?)\.sp", nxt)
                    if bm:
                        errors.append(
                            f"{f.name}:{k + 1}: fontSize 分支使用字面量 {bm.group(1)}sp，必须改用 TypeScale 角色"
                        )
                    if nxt.startswith("}"):
                        break
    return errors, fontSize_lines


def count_hex(ui_files: list[Path]) -> tuple[int, list[str]]:
    locs: list[str] = []
    for f in ui_files:
        if f.name == "Ui.kt":
            continue  # token 定义文件本身允许出现原始色值
        for i, line in enumerate(read(f).splitlines(), 1):
            code = strip_line_comment(line)
            for m in re.finditer(r"Color\(0x[0-9A-Fa-f]{6,8}\)", code):
                locs.append(f"{f.name}:{i}: {m.group(0)}")
    return len(locs), locs


def count_radius_literals(ui_files: list[Path]) -> list[str]:
    locs: list[str] = []
    for f in ui_files:
        for i, line in enumerate(read(f).splitlines(), 1):
            code = strip_line_comment(line)
            for m in re.finditer(r"RoundedCornerShape\(([^)\n]*)\)", code):
                if re.search(r"\d+(?:\.\d+)?\.dp", m.group(1)):
                    locs.append(f"{f.name}:{i}: {m.group(0)}")
    return locs


def check_glass_boundary(ui_files: list[Path], main: Path) -> list[str]:
    errs: list[str] = []
    for f in ui_files:
        code = read(f)
        if f.name != "Ui.kt" and "liquidGlassSurface(" in code:
            errs.append(f"{f.name}: 直接调用 liquidGlassSurface，请改用 mtGlassSurface")
        if "glassSaturatedBlurEffect(" in code:
            errs.append(f"{f.name}: 直接挂整层/顶栏离屏模糊，已禁止")
    ui = read(next(f for f in ui_files if f.name == "Ui.kt"))
    if "fun Modifier.mtGlassSurface(" not in ui:
        errs.append("Ui.kt: 缺少统一玻璃入口 mtGlassSurface")
    if "BackdropFrameGate" in read(main) and "BackdropFrameGate" not in read(
        main.parent / "feature" / "ui" / "LiquidGlass.kt"
    ):
        errs.append("MainActivity.kt: 根后景录制未接 BackdropFrameGate 节流")
    return errs


def check_touch_targets(ui_files: list[Path]) -> list[str]:
    errs: list[str] = []
    for f in ui_files:
        lines = read(f).splitlines()
        for i, raw in enumerate(lines, 1):
            line = strip_line_comment(raw)
            if f.name != "CommonUi.kt" and re.search(r"\.(clickable|combinedClickable)\(", line):
                errs.append(f"{f.name}:{i}: 绕过 cleanClick/cleanCombinedClick 直调 {line.strip()}")
    common = next(f for f in ui_files if f.name == "CommonUi.kt")
    src = read(common)
    for fn in ("fun Modifier.cleanClick(", "fun Modifier.cleanCombinedClick("):
        start = src.find(fn)
        if start < 0:
            errs.append(f"CommonUi.kt: 缺少 {fn}")
            continue
        body = src[start:start + 2600]
        if "minimumInteractiveComponentSize()" not in body:
            errs.append(f"CommonUi.kt: {fn} 未兜底 48dp 触摸热区")
    # CircleButton 调用必须带 contentDescription（多行括号配对）。
    for f in ui_files:
        src = read(f)
        for m in re.finditer(r"\bCircleButton\s*\(", src):
            depth = 1
            j = m.end()
            while j < len(src) and depth > 0:
                if src[j] == "(":
                    depth += 1
                elif src[j] == ")":
                    depth -= 1
                j += 1
            call = src[m.start():j]
            if "contentDescription" not in call:
                line = src.count("\n", 0, m.start()) + 1
                errs.append(f"{f.name}:{line}: CircleButton 缺少 contentDescription")
    return errs


def check_motion(ui_files: list[Path], main: Path) -> tuple[list[str], int]:
    errs: list[str] = []
    literal_count = 0
    targets = list(ui_files) + [main]
    for f in targets:
        for i, raw in enumerate(read(f).splitlines(), 1):
            code = strip_line_comment(raw)
            for m in re.finditer(r"tween\(\s*(?:durationMillis\s*=\s*)?(\d+)", code):
                ms = int(m.group(1))
                if ms <= 0:
                    continue
                literal_count += 1
                if ms > MAX_LITERAL_TWEEN_MS:
                    errs.append(f"{f.name}:{i}: tween({ms}ms) 超过 {MAX_LITERAL_TWEEN_MS}ms")
    return errs, literal_count


def check_motion_v2(ui_files: list[Path], main: Path, motion_files: list[Path]) -> dict:
    """Motion 3.0 静态门禁：字面量缓动/弹簧、无限动画、死动画、delay 台账、按压/预测退场接线。"""
    errs: list[str] = []
    literal_easings: list[str] = []
    literal_springs: list[str] = []
    infinite: list[str] = []
    dead: list[str] = []
    delays: list[str] = []
    collect_pressed: list[str] = []
    position_root: list[str] = []

    page_sources = list(ui_files) + [main]
    for f in page_sources:
        lines = read(f).splitlines()
        for i, raw in enumerate(lines, 1):
            code = strip_line_comment(raw)
            if f.name != MOTION_TOKEN_FILE:
                if re.search(r"CubicBezierEasing\s*\(", code) or re.search(
                    r"\b(FastOutSlowInEasing|LinearOutSlowInEasing|EaseInOut)\b", code
                ):
                    literal_easings.append(f"{f.name}:{i}: {code.strip()}")
                if re.search(r"(?<![\w.])spring\s*\(", code):
                    literal_springs.append(f"{f.name}:{i}: {code.strip()}")
            if f.name != AMBIENT_FILE and "rememberInfiniteTransition(" in code:
                infinite.append(f"{f.name}:{i}")
            if re.search(r"\bdelay\s*\(", code):
                delays.append(f"{f.name}:{i}")
            if re.search(r"collectIsPressedAsState\s*\(\)", code) and not code.lstrip().startswith("import "):
                collect_pressed.append(f"{f.name}:{i}")
            if "positionInRoot(" in code:
                position_root.append(f"{f.name}:{i}")
        whole = "\n".join(strip_line_comment(l) for l in lines)
        for m in re.finditer(r"AnimatedVisibility\s*\(\s*visible\s*=\s*true", whole):
            dead.append(f"{f.name}:{whole.count(chr(10), 0, m.start()) + 1}")
    for f in motion_files:
        if f.name == AMBIENT_FILE:
            continue
        for i, raw in enumerate(read(f).splitlines(), 1):
            code = strip_line_comment(raw)
            if "rememberInfiniteTransition(" in code:
                infinite.append(f"{f.name}:{i}")

    if len(literal_easings) > MAX_LITERAL_EASINGS:
        errs.append(f"Motion 3.0: 字面量缓动 {len(literal_easings)} 处（预算 {MAX_LITERAL_EASINGS}），必须改用 Motion.Std/Decel/Accel/Emphasized/Linear")
    if len(literal_springs) > MAX_LITERAL_SPRINGS:
        errs.append(f"Motion 3.0: 字面量 spring() {len(literal_springs)} 处（预算 {MAX_LITERAL_SPRINGS}），必须改用 Motion.Spring.*")
    if len(infinite) > MAX_INFINITE_TRANSITIONS:
        errs.append(f"Motion 3.0: rememberInfiniteTransition {len(infinite)} 处（预算 {MAX_INFINITE_TRANSITIONS}），统一走 ui/motion/AmbientMotion.kt 单钟")
    if len(dead) > MAX_DEAD_ANIMATIONS:
        errs.append(f"Motion 3.0: 恒真 AnimatedVisibility 死动画 {len(dead)} 处")
    if len(delays) > MAX_DELAY_CALLS:
        errs.append(f"Motion 3.0: ui/*.kt delay() 共 {len(delays)} 处，超过台账上限 {MAX_DELAY_CALLS}")
    if collect_pressed:
        errs.append(f"Motion 3.0: collectIsPressedAsState 仍被 {len(collect_pressed)} 处使用，按压改走 Modifier.motionPress")
    if len(position_root) > MAX_POSITION_IN_ROOT:
        errs.append(f"Motion 3.0: positionInRoot() 共 {len(position_root)} 处，超过预算 {MAX_POSITION_IN_ROOT}")

    common = read(next(f for f in ui_files if f.name == "CommonUi.kt"))
    for fn in ("fun Modifier.cleanClick(", "fun Modifier.cleanCombinedClick("):
        start = common.find(fn)
        if start < 0:
            continue
        body = common[start:start + 2600]
        if "motionPress(" not in body and "motionPressCombined(" not in body:
            errs.append(f"CommonUi.kt: {fn} 未经过 motionPress 原语")
    if "predictiveDismiss(" not in common:
        errs.append("CommonUi.kt: GlassSheet 未接 predictiveDismiss 跟手/预测返回")
    if not any("fun Modifier.motionPress(" in read(f) for f in motion_files):
        errs.append("ui/motion: 缺少 Modifier.motionPress 原语")
    dismiss_follow = next((f for f in motion_files if f.name == "DismissFollow.kt"), None)
    if dismiss_follow is None or "predictiveDismiss(" not in read(dismiss_follow):
        errs.append("ui/motion/DismissFollow.kt: 浮层跟手未接 predictiveDismiss")

    return {
        "errors": errs,
        "metrics": {
            "literalEasingCount": len(literal_easings),
            "literalEasingBudget": MAX_LITERAL_EASINGS,
            "literalSpringCount": len(literal_springs),
            "literalSpringBudget": MAX_LITERAL_SPRINGS,
            "infiniteTransitionCount": len(infinite),
            "infiniteTransitionBudget": MAX_INFINITE_TRANSITIONS,
            "deadAnimationCount": len(dead),
            "deadAnimationBudget": MAX_DEAD_ANIMATIONS,
            "delayCallCount": len(delays),
            "delayCallBudget": MAX_DELAY_CALLS,
            "collectIsPressedCount": len(collect_pressed),
            "positionInRootCount": len(position_root),
            "positionInRootBudget": MAX_POSITION_IN_ROOT,
        },
        "literalEasings": literal_easings,
        "literalSprings": literal_springs,
        "infiniteTransitions": infinite,
        "deadAnimations": dead,
        "delayLedger": delays,
        "collectIsPressed": collect_pressed,
        "positionInRoot": position_root,
    }


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--json", help="把审计结果另存为 JSON")
    args = ap.parse_args()

    script = Path(__file__).resolve()
    repo = script.parents[2] if script.parent.name == "scripts" else Path.cwd()
    ui_dir = repo / "android" / "app" / "src" / "main" / "java" / "com" / "myt" / "cover" / "ui"
    main_kt = ui_dir.parent / "MainActivity.kt"
    ui_files = sorted(ui_dir.glob("*.kt"))
    if not ui_files:
        print(f"ui-audit: 找不到 UI 源码目录 {ui_dir}", file=sys.stderr)
        return 2

    font_bad, font_lines = scan_font_sizes(ui_files)
    hex_count, hex_locs = count_hex(ui_files)
    radius_locs = count_radius_literals(ui_files)
    glass_errs = check_glass_boundary(ui_files, main_kt)
    touch_errs = check_touch_targets(ui_files)
    motion_errs, literal_tweens = check_motion(ui_files, main_kt)
    motion_dir = ui_dir / "motion"
    motion_files = sorted(motion_dir.glob("*.kt")) if motion_dir.is_dir() else []
    v2 = check_motion_v2(ui_files, main_kt, motion_files)

    errors: list[str] = []
    errors += font_bad
    if hex_count > MAX_HEX_OUTSIDE_TOKENS:
        errors.append(
            f"ui/*.kt 原始 Color(0x...) 共 {hex_count} 处，超过基线 {MAX_HEX_OUTSIDE_TOKENS}；请收敛进 Tokens"
        )
    if len(radius_locs) > MAX_RADIUS_LITERALS:
        errors.append(
            f"RoundedCornerShape 数字字面量 {len(radius_locs)} 处，超过基线 {MAX_RADIUS_LITERALS}；请改用 Radius.*"
        )
    errors += glass_errs
    errors += touch_errs
    errors += motion_errs
    errors += v2["errors"]
    if literal_tweens > MAX_LITERAL_TWEENS:
        errors.append(
            f"存在 {literal_tweens} 处 tween 数字字面量，超过基线 {MAX_LITERAL_TWEENS}；请改用 Motion.* 角色"
        )

    report = {
        "ok": not errors,
        "metrics": {
            "uiFiles": len(ui_files),
            "fontSizeLines": font_lines,
            "fontSizeLiteralViolations": len(font_bad),
            "hexOutsideTokens": hex_count,
            "hexOutsideTokensBudget": MAX_HEX_OUTSIDE_TOKENS,
            "radiusLiteralCount": len(radius_locs),
            "radiusLiteralBudget": MAX_RADIUS_LITERALS,
            "literalTweenCount": literal_tweens,
            "literalTweenBudget": MAX_LITERAL_TWEENS,
            "literalTweenMaxMs": MAX_LITERAL_TWEEN_MS,
            **v2["metrics"],
        },
        "errors": errors,
        "hexOutsideTokens": hex_locs,
        "radiusLiterals": radius_locs,
        "motionV2": {k: v for k, v in v2.items() if k not in ("errors", "metrics")},
    }

    print("UI audit")
    for k, v in report["metrics"].items():
        print(f"  {k}: {v}")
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
