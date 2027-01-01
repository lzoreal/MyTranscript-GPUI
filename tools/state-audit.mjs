#!/usr/bin/env node
// 全局可变状态体检：
// 1) 禁止 `static …: Mutex<…>`、`OnceLock<Mutex<…>>`、`LazyLock<Mutex<…>>`（含类型别名写法，别名定义行会被
//    mutex-in-lock 命中）——进程级可变缓存会让状态归属失控；确属跨窗口邮箱/TTL 缓存的，在声明行（或前两行）
//    写 `// state-ok: 理由` 登记。
// 2) 禁止 `static mut`（无理由一律失败）。
// 3) 新的后台任务不得再开 `mpsc` 通道：只允许既有内部命令通道文件（见 MPSC_ALLOW），其余应改用 AppEvent + dispatch。
//    纯不可变初始化闩（`OnceLock<Regex>` / `OnceLock<Vec<Seed>>` / `OnceLock<isize>` / `OnceLock<PathBuf>`）不算可变状态，放行。
//
// 口径：扫描 src/** 与 crates/*/src/** 的 .rs；跳过注释/字符串与 #[cfg(test)] 块。
// 用法：node tools/state-audit.mjs [--json]

import { join, relative, sep } from "node:path";
import { hasStateOk, readRs, walkRs } from "./rs-scan.mjs";

const ROOT = process.cwd();
const asJson = process.argv.includes("--json");
const files = [...walkRs(join(ROOT, "src")), ...walkRs(join(ROOT, "crates"))];

// 既有 mpsc 通道：播放命令、字幕会话、任务内部、测试用模型桩。新文件出现即提示改用 AppEvent。
const MPSC_ALLOW = new Set([
  "src/audio/engine.rs",
  "src/captions.rs",
  "src/task.rs",
  "src/models.rs",
]);

const RULES = [
  {
    kind: "static-mutex",
    re: /\bstatic\s+[A-Z][A-Z0-9_]*\s*:\s*[^;=]*\bMutex\s*</g,
    hint: "static Mutex；挂到实例（AppState/Runtime）或加 `// state-ok: 理由`",
  },
  {
    kind: "mutex-in-lock",
    re: /\b(?:OnceLock|LazyLock)\s*<\s*[^;\n]*\bMutex\s*</g,
    hint: "OnceLock/LazyLock 里套 Mutex；加 `// state-ok: 理由` 或改实例字段",
  },
  { kind: "static-mut", re: /\bstatic\s+mut\b/g, hint: "static mut 一律禁止" },
  {
    kind: "mpsc",
    re: /\bmpsc::(?:sync_)?channel\s*[:(]/g,
    hint: "新的 mpsc 通道；后台结果请走 AppEvent + dispatch 分支",
  },
];

let scanned = 0;
const violations = [];
for (const file of files) {
  scanned++;
  const rel = relative(ROOT, file).split(sep).join("/");
  const { text, code, inTest, lineOf, lines } = readRs(file);
  const seen = new Set();
  for (const rule of RULES) {
    const re = new RegExp(rule.re.source, "g");
    let m;
    while ((m = re.exec(code))) {
      if (inTest(m.index)) continue;
      const line = lineOf(m.index);
      const key = `${line}`;
      if (seen.has(key)) continue;
      seen.add(key);
      if (hasStateOk(lines, line)) continue;
      if (rule.kind === "mpsc" && MPSC_ALLOW.has(rel)) continue;
      violations.push({
        kind: rule.kind,
        file: rel,
        line,
        text: lines[line - 1].trim(),
        hint: rule.hint,
      });
    }
  }
  void text;
}

if (asJson) {
  console.log(JSON.stringify({ scanned, violations }, null, 2));
} else if (violations.length === 0) {
  console.log(
    `state-audit: 通过（扫描 ${scanned} 个文件：未登记的 static Mutex / OnceLock<Mutex> / static mut / 新 mpsc 均为 0）`,
  );
} else {
  console.error(`state-audit: 发现 ${violations.length} 处全局可变状态/通道问题：`);
  for (const v of violations) {
    console.error(`  [${v.kind}] ${v.file}:${v.line}: ${v.text}\n      → ${v.hint}`);
  }
}
process.exit(violations.length === 0 ? 0 : 1);