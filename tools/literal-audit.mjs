#!/usr/bin/env node
// 版心/几何常量体检：页面与组件不得写死 1120 / 1440 / 1068 这类版心宽度（应从 layout.rs / Palette 取）。
// 口径：扫描 src/**/*.rs（除 src/theme/layout.rs 定义处、src/place.rs 测试 fixture），
// 跳过注释、字符串与 #[cfg(test)] 块；命中 1120/1440/1068（可带小数）即失败。
//
// 用法：node tools/literal-audit.mjs [--json]

import { join, relative, sep } from "node:path";
import { readRs, walkRs } from "./rs-scan.mjs";

const ROOT = process.cwd();
const SRC = join(ROOT, "src");
const asJson = process.argv.includes("--json");
const EXEMPT = new Set(["layout.rs", "place.rs"]);
const BANNED_RE = /(?<![\w.])(1120|1440|1068)(?:\.\d*)?(?![\w])/g;
// 1440 只在 UI 相关目录视为版心宽度；feed/ 与 settings/pane_misc.rs 的 1440 是「一天 1440 分钟」。
const WIDTH_1440_DIRS = ["pages/", "app/", "player/", "settings/"];

let scanned = 0;
const violations = [];
for (const file of walkRs(SRC)) {
  const rel = relative(SRC, file).split(sep).join("/");
  if (EXEMPT.has(rel)) continue;
  scanned++;
  const { code, inTest, lineOf, lines } = readRs(file);
  const re = new RegExp(BANNED_RE.source, "g");
  let m;
  while ((m = re.exec(code))) {
    if (inTest(m.index)) continue;
    const val = m[1];
    if (val === "1440") {
      const inUiDir = WIDTH_1440_DIRS.some((d) => rel.startsWith(d)) && rel !== "settings/pane_misc.rs";
      if (!inUiDir) continue;
    }
    const line = lineOf(m.index);
    const snippet = lines[line - 1].trim();
    if (snippet.includes("state-ok:")) continue;
    violations.push({ file: `src/${rel}`, line, text: snippet });
  }
}

if (asJson) {
  console.log(JSON.stringify({ scanned, violations }, null, 2));
} else if (violations.length === 0) {
  console.log(`literal-audit: 通过（扫描 ${scanned} 个文件，生产代码裸版心宽度 0 处）`);
} else {
  console.error(
    `literal-audit: 发现 ${violations.length} 处裸版心宽度（1120/1440/1068，应从 layout.rs / Palette 取）：`,
  );
  for (const v of violations) console.error(`  ${v.file}:${v.line}: ${v.text}`);
}
process.exit(violations.length === 0 ? 0 : 1);