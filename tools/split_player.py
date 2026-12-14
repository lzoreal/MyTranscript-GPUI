#!/usr/bin/env python3
"""player.rs 的 sheet_overlay 手术：拆成 title/body/frame + 每条 Sheet 分支一个方法。"""
import re
from pathlib import Path

P = Path(__file__).resolve().parents[1] / "src/player.rs"
lines = P.read_text(encoding="utf-8").split("\n")


def idx(prefix, start=0):
    for i in range(start, len(lines)):
        if lines[i] == prefix:
            return i
    raise SystemExit(f"找不到锚点: {prefix}")


start = idx("    pub fn sheet_overlay(&mut self, p: &Palette, cx: &mut Context<Self>) -> AnyElement {")
end = idx("    }", idx("            .into_any_element()", start))
title_a = idx("        let (title, tail) = match kind {", start)
body_a = idx("        let mut body = div()", title_a)
frame_a = idx("        let panel = div()", body_a)
match_end = frame_a - 3

arms = [i for i in range(body_a, match_end) if re.match(r"^ {12}Sheet::\w+ =>", lines[i])]
arm_names = {}
pieces = []


def snake(name):
    return re.sub(r"(?<!^)(?=[A-Z])", "_", name).lower()


# sheet_overlay：分发 + 三块
ov = [lines[start], *lines[start + 1:title_a]]
ov += ["        let (title, tail) = self.sheet_title(kind);",
       "        let body = self.sheet_body(kind, p, cx);",
       "        self.sheet_frame(&title, &tail, body, p, cx)", "    }"]
pieces.append(ov)

# sheet_title
title_body = lines[title_a + 1:body_a]
while title_body and title_body[-1].strip() == "":
    title_body.pop()
if title_body and title_body[-1].strip() == "};":
    title_body[-1] = "        }"
pieces.append(["    fn sheet_title(&self, kind: Sheet) -> (&'static str, String) {",
               "        match kind {"] + title_body + ["    }"])

# 每条分支 → 独立方法
arm_fns = []
dispatch = ["        let body = div()", "            .flex()", "            .flex_col()",
            "            .gap(px(6.))", "            .mt(px(10.))", "            .min_h(px(120.));",
            "        match kind {"]
for k, a in enumerate(arms):
    name = re.match(r"^ {12}Sheet::(\w+) =>", lines[a]).group(1)
    fn = f"sheet_arm_{snake(name)}"
    arm_names[name] = fn
    b = arms[k + 1] if k + 1 < len(arms) else match_end
    body_lines = lines[a + 1:b]
    while body_lines and (body_lines[-1].strip() == "" or body_lines[-1].lstrip().startswith("//")):
        body_lines = body_lines[:-1]
    if body_lines and body_lines[-1].strip() == "}" and body_lines[-1].startswith("            }"):
        body_lines = body_lines[:-1]
    if lines[a].endswith("{}") or (len(body_lines) == 1 and body_lines[0].strip() == "}"):
        body_lines = []
    dispatch.append(f"            Sheet::{name} => self.{fn}(body, p, cx),")
    arm_fns += (
        [f"    fn {fn}(&mut self, mut body: Div, p: &Palette, cx: &mut Context<Self>) -> Div {{"]
        + body_lines
        + ["        body", "    }"]
    )
dispatch += ["        }", "    }"]
pieces.append(["    fn sheet_body(&mut self, kind: Sheet, p: &Palette, cx: &mut Context<Self>) -> Div {"] + dispatch)
# 分支方法按 A/B 两组摆放，split_mod 会按名字分文件
pieces.append(arm_fns)

# sheet_frame
frame_body = lines[frame_a:end]
frame_body = [
    "    /// 真壳 `.modal-card`：width min(600px,100%) / padding 20 / radius 8（播控台覆盖成 0）。",
    "    fn sheet_frame(&self, title: &str, tail: &str, body: Div, p: &Palette, cx: &mut Context<Self>) -> AnyElement {",
] + frame_body
pieces.append(frame_body + ["    }"])

new = lines[:start]
for p in pieces:
    new += p + [""]
new += lines[end + 1:]
P.write_text("\n".join(new), encoding="utf-8")
print("sheet_overlay -> title/body/frame +", len(arm_names), "arms")
