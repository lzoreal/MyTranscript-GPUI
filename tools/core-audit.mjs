#!/usr/bin/env node
// 内核纯度体检：crates/mt-core 是纯领域内核，必须保持「零 IO、零 UI、零运行时依赖」：
// 1) crates/mt-core/Cargo.toml 的 [dependencies] 只允许 serde / serde_json；
// 2) crates/mt-core/src/**/*.rs 禁止 std::fs / std::net / std::process / std::thread / ureq:: / reqwest:: / gpui::。
// 跳过注释、字符串与 #[cfg(test)] 块。
//
// 用法：node tools/core-audit.mjs [--json]

import { readFileSync } from "node:fs";
import { join, relative, sep } from "node:path";
import { readRs, walkRs } from "./rs-scan.mjs";

const ROOT = process.cwd();
const asJson = process.argv.includes("--json");
const CORE = join(ROOT, "crates", "mt-core");
const ALLOWED_DEPS = new Set(["serde", "serde_json"]);
const BANNED_RE =
  /\bstd::fs\b|\bstd::net\b|\bstd::process\b|\bstd::thread\b|\bureq::|\breqwest::|\bgpui::/g;

const violations = [];

// 1) 依赖白名单：读 [dependencies] 段
const toml = readFileSync(join(CORE, "Cargo.toml"), "utf8");
let inDeps = false;
const lines = toml.split(/\r?\n/);
for (let i = 0; i < lines.length; i++) {
  const raw = lines[i];
  const line = raw.replace(/#.*/, "").trim();
  if (/^\[/.test(line)) {
    inDeps = /^\[dependencies\]$/.test(line);
    continue;
  }
  if (!inDeps || line === "") continue;
  const m = line.match(/^("?[A-Za-z0-9_-]+"?(?:\.[A-Za-z0-9_-]+)?)\s*=/);
  if (!m) continue;
  const name = m[1].split(".")[0].replaceAll('"', "");
  if (!ALLOWED_DEPS.has(name)) {
    violations.push({
      kind: "dep",
      file: "crates/mt-core/Cargo.toml",
      line: i + 1,
      text: raw.trim(),
      hint: `mt-core 只允许 ${[...ALLOWED_DEPS].join(" / ")}`,
    });
  }
}

// 2) 源码纯度
let scanned = 0;
for (const file of walkRs(join(CORE, "src"))) {
  scanned++;
  const rel = relative(ROOT, file).split(sep).join("/");
  const { inTest, lineOf, lines: srcLines, code } = readRs(file);
  const re = new RegExp(BANNED_RE.source, "g");
  let m;
  while ((m = re.exec(code))) {
    if (inTest(m.index)) continue;
    const line = lineOf(m.index);
    violations.push({
      kind: "import",
      file: rel,
      line,
      text: srcLines[line - 1].trim(),
      hint: "mt-core 不得触碰 IO / 网络 / 线程 / UI；能力放到 services 或调用方注入",
    });
  }
}

if (asJson) {
  console.log(JSON.stringify({ scanned, violations }, null, 2));
} else if (violations.length === 0) {
  console.log(
    `core-audit: 通过（mt-core ${scanned} 个源文件零 IO/UI 依赖；Cargo 依赖 ⊆ {${[...ALLOWED_DEPS].join(", ")}}）`,
  );
} else {
  console.error(`core-audit: 发现 ${violations.length} 处内核污染：`);
  for (const v of violations) {
    console.error(`  [${v.kind}] ${v.file}:${v.line}: ${v.text}\n      → ${v.hint}`);
  }
}
process.exit(violations.length === 0 ? 0 : 1);